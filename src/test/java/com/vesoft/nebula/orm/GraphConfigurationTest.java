package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import org.junit.jupiter.api.Test;

class GraphConfigurationTest {
    @Test
    void graphIsPropagatedToQueryAndUpdate() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
            .graph("my_graph")
            .executor(executor)
            .addMapper(PlayerMapper.class)
            .build();
        try (NebulaOgmSession session = factory.openSession()) {
            assertEquals("my_graph", session.getConfiguration().getGraph());
            PlayerMapper mapper = session.getMapper(PlayerMapper.class);
            mapper.findById(1L);
            mapper.insert(11, "Alice", 10);
        }
        assertTrue(executor.getHistory().get(0).startsWith("my_graph::"));
        assertTrue(executor.getHistory().get(1).startsWith("my_graph::"));
    }

    @Test
    void lastGraphSetterWins() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
            .graph("first")
            .graph("second")
            .executor(executor)
            .build();
        try (NebulaOgmSession session = factory.openSession()) {
            assertEquals("second", session.getConfiguration().getGraph());
        }
    }

    @Test
    void graphIsRequired() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
            () -> new NebulaOrmBuilder().executor(executor).build());
        assertEquals("graph is required", error.getMessage());
        assertThrows(IllegalArgumentException.class,
            () -> new NebulaOrmBuilder().graph("  ").executor(executor).build());
    }
}
