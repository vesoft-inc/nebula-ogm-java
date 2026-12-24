package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.ByteString;
import com.vesoft.nebula.driver.graph.ErrorCode;
import com.vesoft.nebula.driver.graph.data.ResultSet;
import com.vesoft.nebula.driver.graph.data.StreamingResultSet;
import com.vesoft.nebula.driver.graph.data.ValueWrapper;
import com.vesoft.nebula.driver.graph.decode.ColumnType;
import com.vesoft.nebula.driver.graph.net.NebulaClient;
import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.exception.GqlExecutionException;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.fixture.Player;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.plugin.GqlInterceptor;
import com.vesoft.nebula.orm.plugin.LoggingGqlInterceptor;
import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.proto.common.Status;
import com.vesoft.nebula.proto.graph.ExecuteFinal;
import com.vesoft.nebula.proto.graph.NestedVector;
import com.vesoft.nebula.proto.graph.RowType;
import com.vesoft.nebula.proto.graph.StreamingExecuteResponse;
import com.vesoft.nebula.proto.graph.ValueType;
import com.vesoft.nebula.proto.graph.VectorBatch;
import com.vesoft.nebula.proto.graph.VectorCommonMetaData;
import com.vesoft.nebula.proto.graph.VectorTableMetaData;
import io.grpc.Context;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class InterceptorCacheAndStreamingTest {

    @Test
    void executesInterceptorChainInOrderAndAllowsRewriting() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(
                Collections.singletonList(
                        NebulaRow.of(mapOf("id", 1L, "name", "Alice", "age", 25))));
        List<String> trace = new ArrayList<>();

        GqlInterceptor outer =
            invocation -> {
                trace.add("outer:before:" + invocation.getStatementId());
                Object result = invocation.proceed();
                trace.add("outer:after");
                return result;
            };
        GqlInterceptor rewriter =
            invocation -> {
                trace.add("rewriter:" + invocation.getOperationType());
                invocation.setGql("/* audited */ " + invocation.getGql());
                return invocation.proceed();
            };

        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder()
                        .graph("sports")
                        .executor(executor)
                        .addInterceptor(outer)
                        .addInterceptor(new LoggingGqlInterceptor(0L))
                        .addInterceptor(rewriter)
                        .addMapper(PlayerMapper.class)
                        .build();

        try (NebulaOgmSession session = factory.openSession()) {
            Player player = session.getMapper(PlayerMapper.class).findById(1L);
            assertEquals("Alice", player.getName());
        }
        assertEquals(
                Arrays.asList(
                        "outer:before:" + PlayerMapper.class.getName() + ".findById",
                        "rewriter:QUERY",
                        "outer:after"),
                trace);
        assertTrue(executor.getHistory().get(0).startsWith("sports::/* audited */ MATCH"));
    }

    @Test
    void cachesRepeatedQueriesWithinSessionAndEvictsOnWriteOrClear() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(
                Collections.singletonList(
                        NebulaRow.of(mapOf("id", 1L, "name", "Alice", "age", 25))));

        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder()
                        .graph("sports")
                        .executor(executor)
                        .localCacheEnabled(true)
                        .addMapper(PlayerMapper.class)
                        .addEntity(Player.class)
                        .build();

        try (NebulaOgmSession session = factory.openSession()) {
            PlayerMapper mapper = session.getMapper(PlayerMapper.class);
            assertEquals("Alice", mapper.findById(1L).getName());
            assertEquals("Alice", mapper.findById(1L).getName());
            assertEquals(1, executor.getHistory().size());

            // Clear cache forces a fresh hit
            session.clearCache();
            assertEquals("Alice", mapper.findById(1L).getName());
            assertEquals(2, executor.getHistory().size());

            // Any write invalidates local cache
            mapper.update(1L, "Alice2", 26);
            assertEquals(3, executor.getHistory().size());
            assertEquals("Alice", mapper.findById(1L).getName());
            assertEquals(4, executor.getHistory().size());
        }
    }

    @Test
    void streamsRowsFromRealStreamingResultSetAndReleasesBeforeReturningClient() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        AtomicBoolean streamReleased = new AtomicBoolean(false);
        StreamingResultSet stream =
                createStreamingResult(
                        Arrays.asList(
                                metadata("id"), batch(10L, 20L), batch(30L), successFinal()),
                        streamReleased);

        when(pool.getClient()).thenReturn(client);
        when(client.streamingExecute("MATCH (n@Player) RETURN n.id AS id", 5000L))
                .thenReturn(stream);

        NebulaDriverExecutor executor =
                NebulaDriverExecutor.builder(pool, "sports")
                        .requestTimeoutMs(5000L)
                        .skipGraphSelection(true)
                        .build();
        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder().graph("sports").executor(executor).build();

        List<Long> ids = new ArrayList<>();
        try (NebulaOgmSession session = factory.openSession();
                Cursor<Long> cursor =
                        session.queryCursor(
                                "MATCH (n@Player) RETURN n.id AS id",
                                Collections.emptyMap(),
                                Long.class)) {
            for (Long id : cursor) {
                ids.add(id);
            }
            assertTrue(cursor.isConsumed());
            assertTrue(cursor.isClosed());
        }
        assertEquals(Arrays.asList(10L, 20L, 30L), ids);
        assertTrue(streamReleased.get());
        verify(client, never()).execute(anyString());
        verify(pool, times(1)).returnClient(client);
    }

    @Test
    void reportsMidStreamFailureAndReleasesResources() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        AtomicBoolean streamReleased = new AtomicBoolean(false);
        StreamingExecuteResponse errorFinal =
                StreamingExecuteResponse.newBuilder()
                        .setFinal(
                                ExecuteFinal.newBuilder()
                                        .setStatus(
                                                Status.newBuilder()
                                                        .setCode(ByteString.copyFromUtf8("42000"))
                                                        .setMessage(
                                                                ByteString.copyFromUtf8(
                                                                        "stream broken"))))
                        .build();
        StreamingResultSet stream =
                createStreamingResult(Arrays.asList(metadata("id"), errorFinal), streamReleased);

        when(pool.getClient()).thenReturn(client);
        when(client.streamingExecute("MATCH (n) RETURN n.id AS id")).thenReturn(stream);

        NebulaDriverExecutor executor =
                NebulaDriverExecutor.builder(pool, "sports").skipGraphSelection(true).build();
        try (Cursor<NebulaRow> cursor = executor.stream("sports", "MATCH (n) RETURN n.id AS id")) {
            GqlExecutionException error =
                    assertThrows(
                            GqlExecutionException.class,
                        () -> cursor.iterator().hasNext());
            assertTrue(error.getMessage().contains("stream broken"), error.getMessage());
            assertEquals("MATCH (n) RETURN n.id AS id", error.getGql());
        }
        assertTrue(streamReleased.get());
        verify(pool, times(1)).returnClient(client);
    }

    @Test
    void supportsSingleClientModeUnwrapsNestedCollectionsAndExposesErrorCode() throws Exception {
        NebulaClient client = mock(NebulaClient.class);
        ResultSet ok = mock(ResultSet.class);
        ResultSet.Record record = mock(ResultSet.Record.class);
        when(ok.isSucceeded()).thenReturn(true);
        when(ok.getColumnNames()).thenReturn(Collections.singletonList("tags"));
        when(ok.hasNext()).thenReturn(true, false);
        when(ok.next()).thenReturn(record);
        List<ValueWrapper> rawList =
                Arrays.asList(
                        new ValueWrapper("a", ColumnType.COLUMN_TYPE_STRING),
                        new ValueWrapper("b", ColumnType.COLUMN_TYPE_STRING));
        when(record.get(0)).thenReturn(new ValueWrapper(rawList, ColumnType.COLUMN_TYPE_LIST));
        when(client.execute("RETURN LIST['a', 'b'] AS tags", 3000L)).thenReturn(ok);

        NebulaDriverExecutor executor =
                NebulaDriverExecutor.builder(client, "sports")
                        .requestTimeoutMs(3000L)
                        .skipGraphSelection(true)
                        .build();

        List<NebulaRow> rows = executor.query("sports", "RETURN LIST['a', 'b'] AS tags");
        assertEquals(Arrays.asList("a", "b"), rows.get(0).get("tags"));

        ResultSet failed = mock(ResultSet.class);
        when(failed.isSucceeded()).thenReturn(false);
        when(failed.getErrorCode()).thenReturn(ErrorCode.DATA_EXCEPTION);
        when(failed.getErrorMessage()).thenReturn("invalid gql");
        when(client.execute("BAD GQL", 3000L)).thenReturn(failed);

        GqlExecutionException ex =
                assertThrows(
                        GqlExecutionException.class, () -> executor.query("sports", "BAD GQL"));
        assertEquals(ErrorCode.DATA_EXCEPTION, ex.getErrorCode());
        assertEquals("invalid gql", ex.getErrorMessage());
        assertEquals("BAD GQL", ex.getGql());
        assertFalse(ex.getMessage().isEmpty());
    }

    private static StreamingResultSet createStreamingResult(
            List<StreamingExecuteResponse> responses, AtomicBoolean released) {
        Context.CancellableContext context = Context.current().withCancellation();
        StreamingResultSet result =
                new StreamingResultSet(responses.iterator(), context, () -> released.set(true));
        result.initialize();
        return result;
    }

    private static StreamingExecuteResponse metadata(String columnName) {
        VectorTableMetaData metadata =
                VectorTableMetaData.newBuilder()
                        .setIsLittleEndian(true)
                        .setRowType(
                                RowType.newBuilder()
                                        .setNumColumns(1)
                                        .addColumnNames(columnName)
                                        .addColumnTypes(
                                                ValueType.newBuilder()
                                                        .setValueType(
                                                                ByteString.copyFrom(
                                                                        new byte[] {0x0b}))))
                        .build();
        return StreamingExecuteResponse.newBuilder().setMetadata(metadata).build();
    }

    private static StreamingExecuteResponse batch(long... values) {
        ByteBuffer data =
                ByteBuffer.allocate(values.length * Long.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (long value : values) {
            data.putLong(value);
        }
        NestedVector vector =
                NestedVector.newBuilder()
                        .setCommonMetaData(
                                VectorCommonMetaData.newBuilder()
                                        .setNumRecords(values.length)
                                        .setVectorContentType(0x102))
                        .setVectorData(ByteString.copyFrom(data.array()))
                        .build();
        return StreamingExecuteResponse.newBuilder()
                .setBatch(VectorBatch.newBuilder().addVectors(vector))
                .build();
    }

    private static StreamingExecuteResponse successFinal() {
        return StreamingExecuteResponse.newBuilder()
                .setFinal(
                        ExecuteFinal.newBuilder()
                                .setStatus(
                                        Status.newBuilder()
                                                .setCode(ByteString.copyFromUtf8("00000"))))
                .build();
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}
