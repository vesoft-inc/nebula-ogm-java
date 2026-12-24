package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.fixture.MovieGenreMapper;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "NEBULA_ADDRESS", matches = ".+")
@EnabledIfEnvironmentVariable(named = "NEBULA_GRAPH", matches = ".+")
class NebulaDriverIntegrationTest {
    @Mapper
    interface EchoMapper {
        @Select("RETURN #{value} AS echoed")
        String echo(@Param("value") String value);
    }

    @Test
    void executesMapperAgainstRealServer() throws Exception {
        String graph = requiredEnv("NEBULA_GRAPH");
        NebulaPool pool = NebulaPool.builder(requiredEnv("NEBULA_ADDRESS"),
            requiredEnv("NEBULA_USER"), requiredEnv("NEBULA_PASSWORD")).build();
        try {
            NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                .graph(graph)
                .executor(new NebulaDriverExecutor(pool, graph))
                .addMapper(EchoMapper.class)
                .build();
            try (NebulaOgmSession session = factory.openSession()) {
                assertEquals(
                        "O'Neil\\path", session.getMapper(EchoMapper.class).echo("O'Neil\\path"));
            }
        } finally {
            pool.close();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_WRITE_TEST", matches = "true")
    void executesInsertModesAgainstRealServer() throws Exception {
        String graph = requiredEnv("NEBULA_GRAPH");
        long playerId = Long.parseLong(requiredEnv("NEBULA_TEST_PLAYER_ID"));
        long movieId = Long.parseLong(requiredEnv("NEBULA_TEST_MOVIE_ID"));
        long genreId = Long.parseLong(requiredEnv("NEBULA_TEST_GENRE_ID"));
        NebulaPool pool = NebulaPool.builder(requiredEnv("NEBULA_ADDRESS"),
            requiredEnv("NEBULA_USER"), requiredEnv("NEBULA_PASSWORD")).build();
        try {
            NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                .graph(graph)
                .executor(new NebulaDriverExecutor(pool, graph))
                .addMapper(PlayerMapper.class)
                .addMapper(MovieGenreMapper.class)
                .build();
            try (NebulaOgmSession session = factory.openSession()) {
                PlayerMapper player = session.getMapper(PlayerMapper.class);
                MovieGenreMapper edges = session.getMapper(MovieGenreMapper.class);
                assertNull(player.findById(playerId), "Use a previously unused player ID");
                assertEquals(
                        Long.valueOf(0),
                        edges.count(movieId, genreId),
                        "Use endpoints without an existing edge");
                player.insert(playerId, "O'Neil\\path", 10);
                assertEquals("O'Neil\\path", player.findById(playerId).getName());
                player.insertOrIgnore(playerId, "Ignored", 11);
                assertEquals("O'Neil\\path", player.findById(playerId).getName());
                player.insertOrReplace(playerId, "Replaced", 12);
                assertEquals("Replaced", player.findById(playerId).getName());
                player.insertOrUpdate(playerId, "Upserted", 13);
                assertEquals("Upserted", player.findById(playerId).getName());
                player.update(playerId, "Updated", 14);
                assertEquals("Updated", player.findById(playerId).getName());
                assertEquals(Integer.valueOf(14), player.findById(playerId).getAge());
                edges.insert(movieId, genreId);
                assertEquals(Long.valueOf(1), edges.count(movieId, genreId));
                edges.insertOrIgnore(movieId, genreId);
                edges.insertOrReplace(movieId, genreId);
                edges.insertOrUpdate(movieId, genreId);
                assertEquals(Long.valueOf(1), edges.count(movieId, genreId));
                edges.delete(movieId, genreId);
                assertEquals(Long.valueOf(0), edges.count(movieId, genreId));
                player.delete(playerId);
                assertNull(player.findById(playerId));
                player.insert(playerId, "Detach", 15);
                player.detachDelete(playerId);
                assertNull(player.findById(playerId));
            }
        } finally {
            pool.close();
        }
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value;
    }
}
