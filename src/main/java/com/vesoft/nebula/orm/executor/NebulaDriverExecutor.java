package com.vesoft.nebula.orm.executor;

import com.vesoft.nebula.driver.graph.data.ExtraInfo;
import com.vesoft.nebula.driver.graph.data.ResultSet;
import com.vesoft.nebula.driver.graph.data.StreamingResultSet;
import com.vesoft.nebula.driver.graph.net.NebulaClient;
import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.exception.GqlExecutionException;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.DefaultCursor;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Adapter around Nebula Java Driver execution supporting {@link NebulaPool}, single {@link
 * NebulaClient}, custom {@link GqlTransport}, per-request timeouts, optional graph pre-selection,
 * and forward-only {@link StreamingResultSet} cursors.
 */
public class NebulaDriverExecutor implements GqlExecutor, AutoCloseable {

    public interface GqlTransport {
        List<NebulaRow> query(String graph, String gql);

        int update(String graph, String gql);

        default Cursor<NebulaRow> stream(String graph, String gql) {
            return new DefaultCursor<>(query(graph, gql).iterator(), null);
        }
    }

    private final GqlTransport transport;
    private final NebulaPool pool;
    private final NebulaClient directClient;
    private final String graph;
    private final long requestTimeoutMs;
    private final boolean skipGraphSelection;

    public NebulaDriverExecutor(GqlTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.pool = null;
        this.directClient = null;
        this.graph = null;
        this.requestTimeoutMs = 0L;
        this.skipGraphSelection = false;
    }

    /** The caller owns the supplied pool. Graph names are restricted to ASCII identifiers. */
    public NebulaDriverExecutor(NebulaPool pool, String graph) {
        this(pool, null, graph, 0L, false);
    }

    /**
     * Create an executor backed by a single caller-managed {@link NebulaClient}. Graph names are
     * restricted to ASCII identifiers.
     */
    public NebulaDriverExecutor(NebulaClient client, String graph) {
        this(null, Objects.requireNonNull(client, "client"), graph, 0L, false);
    }

    private NebulaDriverExecutor(
            NebulaPool pool,
            NebulaClient directClient,
            String graph,
            long requestTimeoutMs,
            boolean skipGraphSelection) {
        if (pool == null && directClient == null) {
            throw new NullPointerException("pool");
        }
        if (graph == null || !graph.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("graph must be an ASCII identifier");
        }
        if (requestTimeoutMs < 0) {
            throw new IllegalArgumentException("requestTimeoutMs must be nonnegative");
        }
        this.transport = null;
        this.pool = pool;
        this.directClient = directClient;
        this.graph = graph;
        this.requestTimeoutMs = requestTimeoutMs;
        this.skipGraphSelection = skipGraphSelection;
    }

    public static Builder builder(NebulaPool pool, String graph) {
        return new Builder(Objects.requireNonNull(pool, "pool"), null, graph);
    }

    public static Builder builder(NebulaClient client, String graph) {
        return new Builder(null, Objects.requireNonNull(client, "client"), graph);
    }

    public static final class Builder {
        private final NebulaPool pool;
        private final NebulaClient directClient;
        private final String graph;
        private long requestTimeoutMs;
        private boolean skipGraphSelection;

        private Builder(NebulaPool pool, NebulaClient directClient, String graph) {
            this.pool = pool;
            this.directClient = directClient;
            this.graph = graph;
        }

        /** Configure a positive per-statement RPC timeout in milliseconds. */
        public Builder requestTimeoutMs(long requestTimeoutMs) {
            if (requestTimeoutMs < 0) {
                throw new IllegalArgumentException("requestTimeoutMs must be nonnegative");
            }
            this.requestTimeoutMs = requestTimeoutMs;
            return this;
        }

        /**
         * Skip sending {@code SESSION SET GRAPH} before each statement when the underlying {@link
         * NebulaPool} or {@link NebulaClient} already selected the target graph.
         */
        public Builder skipGraphSelection(boolean skipGraphSelection) {
            this.skipGraphSelection = skipGraphSelection;
            return this;
        }

        public NebulaDriverExecutor build() {
            return new NebulaDriverExecutor(
                    pool, directClient, graph, requestTimeoutMs, skipGraphSelection);
        }
    }

    @Override
    public List<NebulaRow> query(String graph, String gql) {
        if (transport != null) {
            return transport.query(graph, gql);
        }
        return execute(
                graph,
                gql,
            result -> {
                List<NebulaRow> rows = new ArrayList<NebulaRow>();
                List<String> columns = result.getColumnNames();
                while (result.hasNext()) {
                    rows.add(toRow(columns, result.next()));
                }
                return rows;
            });
    }

    @Override
    public int update(String graph, String gql) {
        if (transport != null) {
            return transport.update(graph, gql);
        }
        return execute(
                graph,
                gql,
            result -> {
                ExtraInfo info = result.getExtraInfo();
                // The driver also returns an all-zero ExtraInfo when summary is absent.
                if (info == null) {
                    return 0;
                }
                long affected = Math.addExact(info.getAffectedNodes(), info.getAffectedEdges());
                return affected == 0 ? 0 : Math.toIntExact(affected);
            });
    }

    @Override
    public Cursor<NebulaRow> stream(String requestedGraph, String gql) {
        if (transport != null) {
            return transport.stream(requestedGraph, gql);
        }
        validateGraph(requestedGraph);
        NebulaClient client = null;
        StreamingResultSet streaming = null;
        try {
            client = borrowClient();
            selectGraphIfNeeded(client);
            streaming =
                    requestTimeoutMs > 0
                            ? client.streamingExecute(gql, requestTimeoutMs)
                            : client.streamingExecute(gql);
            final NebulaClient ownedClient = client;
            final StreamingResultSet ownedStream = streaming;
            final AtomicBoolean released = new AtomicBoolean(false);
            Runnable release =
                () -> {
                    if (released.compareAndSet(false, true)) {
                        try {
                            ownedStream.close();
                        } finally {
                            returnClient(ownedClient);
                        }
                    }
                };
            Iterator<NebulaRow> iterator = new StreamingRowIterator(ownedStream, gql, release);
            return new DefaultCursor<>(iterator, release);
        } catch (RuntimeException e) {
            cleanupFailedStream(streaming, client);
            throw e;
        } catch (Exception e) {
            cleanupFailedStream(streaming, client);
            throw new GqlExecutionException("Nebula streaming execution failed", gql, e);
        }
    }

    private <T> T execute(
            String requestedGraph, String gql, java.util.function.Function<ResultSet, T> convert) {
        validateGraph(requestedGraph);
        NebulaClient client = null;
        try {
            client = borrowClient();
            selectGraphIfNeeded(client);
            ResultSet result =
                    requestTimeoutMs > 0
                            ? client.execute(gql, requestTimeoutMs)
                            : client.execute(gql);
            if (!result.isSucceeded()) {
                throw new GqlExecutionException(
                        "Nebula query failed ("
                                + result.getErrorCode()
                                + "): "
                                + result.getErrorMessage(),
                        result.getErrorCode(),
                        result.getErrorMessage(),
                        gql);
            }
            return convert.apply(result);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new GqlExecutionException("Nebula execution failed", gql, e);
        } finally {
            returnClient(client);
        }
    }

    private void validateGraph(String requestedGraph) {
        if (!graph.equals(requestedGraph)) {
            throw new IllegalArgumentException(
                    "Executor graph does not match configured graph: " + requestedGraph);
        }
    }

    private NebulaClient borrowClient() throws Exception {
        return directClient != null ? directClient : pool.getClient();
    }

    private void returnClient(NebulaClient client) {
        if (pool != null && client != null) {
            pool.returnClient(client);
        }
    }

    private void selectGraphIfNeeded(NebulaClient client) throws Exception {
        if (skipGraphSelection) {
            return;
        }
        String selectStmt = "SESSION SET GRAPH \"" + graph + "\"";
        ResultSet selected =
                requestTimeoutMs > 0
                        ? client.execute(selectStmt, requestTimeoutMs)
                        : client.execute(selectStmt);
        if (!selected.isSucceeded()) {
            throw new GqlExecutionException(
                    "Nebula graph selection failed ("
                            + selected.getErrorCode()
                            + "): "
                            + selected.getErrorMessage(),
                    selected.getErrorCode(),
                    selected.getErrorMessage(),
                    selectStmt);
        }
    }

    private void cleanupFailedStream(StreamingResultSet streaming, NebulaClient client) {
        try {
            if (streaming != null) {
                streaming.close();
            }
        } finally {
            returnClient(client);
        }
    }

    private static NebulaRow toRow(List<String> columns, ResultSet.Record record) {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        for (int i = 0; i < columns.size(); i++) {
            String column = columns.get(i);
            if (values.containsKey(column)) {
                throw new IllegalStateException("Duplicate result column: " + column);
            }
            values.put(column, TypeHandlerRegistry.unwrapNebulaValue(record.get(i)));
        }
        return new NebulaRow(values);
    }

    private static final class StreamingRowIterator implements Iterator<NebulaRow> {
        private final StreamingResultSet stream;
        private final String gql;
        private final Runnable release;
        private List<String> columns;

        StreamingRowIterator(StreamingResultSet stream, String gql, Runnable release) {
            this.stream = stream;
            this.gql = gql;
            this.release = release;
        }

        @Override
        public boolean hasNext() {
            boolean more = stream.hasNext();
            if (!more && stream.getError() != null) {
                Throwable err = stream.getError();
                release.run();
                throw new GqlExecutionException(
                        "Nebula streaming query failed: " + err.getMessage(), gql, err);
            }
            return more;
        }

        @Override
        public NebulaRow next() {
            if (!hasNext()) {
                throw new NoSuchElementException("No more rows in stream");
            }
            if (columns == null) {
                columns = stream.getColumnNames();
            }
            return toRow(columns, stream.next());
        }
    }

    /** The caller owns and closes the pool or client supplied to the constructor. */
    @Override
    public void close() {
        // The pool or client may be shared by multiple executors.
    }
}
