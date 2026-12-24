package com.vesoft.nebula.orm.executor;

import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.DefaultCursor;
import java.util.List;

/** Low-level execution contract for running rendered GQL against a NebulaGraph graph. */
public interface GqlExecutor {
    List<NebulaRow> query(String graph, String gql);

    int update(String graph, String gql);

    /**
     * Stream query results row-by-row. Implementations backed by NebulaGraph 5.x streaming RPCs
     * override this to avoid buffering the full result set in memory.
     */
    default Cursor<NebulaRow> stream(String graph, String gql) {
        List<NebulaRow> rows = query(graph, gql);
        return new DefaultCursor<>(rows.iterator(), null);
    }
}
