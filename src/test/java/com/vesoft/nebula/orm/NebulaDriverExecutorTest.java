package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vesoft.nebula.driver.graph.data.ExtraInfo;
import com.vesoft.nebula.driver.graph.data.ResultSet;
import com.vesoft.nebula.driver.graph.data.ValueWrapper;
import com.vesoft.nebula.driver.graph.net.NebulaClient;
import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.fixture.MovieGenreMapper;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class NebulaDriverExecutorTest {
    @Test
    void mapsRowsAndReturnsClient() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        final ResultSet result = mock(ResultSet.class);
        final ResultSet.Record record = mock(ResultSet.Record.class);
        final ValueWrapper value = mock(ValueWrapper.class);
        when(pool.getClient()).thenReturn(client);
        mockGraphSelection(client);
        when(client.execute("RETURN 42 AS value")).thenReturn(result);
        when(result.isSucceeded()).thenReturn(true);
        when(result.getColumnNames()).thenReturn(Arrays.asList("value"));
        when(result.hasNext()).thenReturn(true, false);
        when(result.next()).thenReturn(record);
        when(record.get(0)).thenReturn(value);
        when(value.getValue()).thenReturn(42L);

        List<NebulaRow> rows =
                new NebulaDriverExecutor(pool, "graph").query("graph", "RETURN 42 AS value");
        assertEquals(42L, rows.get(0).get("value"));
        verify(pool).returnClient(client);
    }

    @Test
    void reportsAffectedCountAndUnknownSummary() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        final ResultSet result = mock(ResultSet.class);
        ExtraInfo info = new ExtraInfo();
        info.setAffectedNodes(2);
        info.setAffectedEdges(3);
        when(pool.getClient()).thenReturn(client);
        mockGraphSelection(client);
        when(client.execute("write")).thenReturn(result);
        when(result.isSucceeded()).thenReturn(true);
        when(result.getExtraInfo()).thenReturn(info, new ExtraInfo(), null);
        NebulaDriverExecutor executor = new NebulaDriverExecutor(pool, "graph");
        assertEquals(5, executor.update("graph", "write"));
        assertEquals(0, executor.update("graph", "write"));
        assertEquals(0, executor.update("graph", "write"));
        verify(pool, times(3)).returnClient(client);
        verify(client, times(3)).execute("SESSION SET GRAPH \"graph\"");
    }

    @Test
    void reportsServerErrorAndAlwaysReturnsClient() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        final ResultSet result = mock(ResultSet.class);
        when(pool.getClient()).thenReturn(client);
        mockGraphSelection(client);
        when(client.execute("bad")).thenReturn(result);
        when(result.getErrorMessage()).thenReturn("bad query");
        NebulaDriverExecutor executor = new NebulaDriverExecutor(pool, "graph");
        assertTrue(assertThrows(IllegalStateException.class, () -> executor.query("graph", "bad"))
            .getMessage().contains("bad query"));
        verify(pool).returnClient(client);
        assertThrows(IllegalArgumentException.class, () -> executor.query("other", "bad"));
        verify(pool, times(1)).getClient();
    }

    @Test
    void returnsClientWhenGraphSelectionFails() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        ResultSet selection = mock(ResultSet.class);
        when(pool.getClient()).thenReturn(client);
        when(client.execute("SESSION SET GRAPH \"graph\"")).thenReturn(selection);
        when(selection.getErrorMessage()).thenReturn("unknown graph");
        NebulaDriverExecutor executor = new NebulaDriverExecutor(pool, "graph");
        assertTrue(assertThrows(IllegalStateException.class, () -> executor.query("graph", "query"))
            .getMessage().contains("unknown graph"));
        verify(pool).returnClient(client);
        verify(client, never()).execute("query");
        assertThrows(
                IllegalArgumentException.class, () -> new NebulaDriverExecutor(pool, "bad\"graph"));
    }

    @Test
    void forwardsMapperInsertAndMatchInsertToDriver() throws Exception {
        NebulaPool pool = mock(NebulaPool.class);
        NebulaClient client = mock(NebulaClient.class);
        final ResultSet result = mock(ResultSet.class);
        ExtraInfo info = new ExtraInfo();
        info.setAffectedNodes(1);
        String node = "INSERT OR REPLACE (@Player{id: 11, name: 'Alice2', age: 10})";
        final String edge =
                "MATCH (n@Movie{id: 10000}) MATCH (m@Genre{id: 11002}) INSERT "
                    + "(n)-[@WithGenre]->(m)";
        when(pool.getClient()).thenReturn(client);
        mockGraphSelection(client);
        when(client.execute(node)).thenReturn(result);
        when(client.execute(edge)).thenReturn(result);
        when(result.isSucceeded()).thenReturn(true);
        when(result.getExtraInfo()).thenReturn(info);
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
            .graph("graph")
            .executor(new NebulaDriverExecutor(pool, "graph"))
            .addMapper(PlayerMapper.class)
            .addMapper(MovieGenreMapper.class)
            .build();
        try (NebulaOgmSession session = factory.openSession()) {
            assertEquals(
                    1, session.getMapper(PlayerMapper.class).insertOrReplace(11L, "Alice2", 10));
            assertEquals(1, session.getMapper(MovieGenreMapper.class).insert(10000L, 11002L));
        }
        verify(client).execute(node);
        verify(client).execute(edge);
        verify(pool, times(2)).returnClient(client);
    }

    private static void mockGraphSelection(NebulaClient client) throws Exception {
        ResultSet selection = mock(ResultSet.class);
        when(selection.isSucceeded()).thenReturn(true);
        when(client.execute("SESSION SET GRAPH \"graph\"")).thenReturn(selection);
    }
}
