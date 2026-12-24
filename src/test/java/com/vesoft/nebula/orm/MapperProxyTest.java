package com.vesoft.nebula.orm;

import com.vesoft.nebula.orm.annotation.Insert;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.fixture.ActorMovie;
import com.vesoft.nebula.orm.fixture.ActorMovieMapper;
import com.vesoft.nebula.orm.fixture.MovieGenreMapper;
import com.vesoft.nebula.orm.fixture.Player;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class MapperProxyTest {

    @Mapper
    public interface ListAliasMapper {
        @Insert(
                "<script>VALUES <foreach collection=\"list\" item=\"v\" "
                    + "separator=\",\">(#{v})</foreach></script>")
        int insertBatch(List<Integer> values);
    }

    @Test
    void shouldSendBatchInsertAsOneStatement() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextUpdateCount(6);
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder().graph("movie").executor(executor)
            .addMapper(ActorMovieMapper.class).addMapper(ListAliasMapper.class).build();
        try (NebulaOgmSession session = factory.openSession()) {
            ActorMovieMapper mapper = session.getMapper(ActorMovieMapper.class);
            Assertions.assertEquals(6, mapper.insertBatch(Arrays.asList(
                new ActorMovie(2, 20001, "Movie1"), new ActorMovie(3, 20002, "O'Neil\\Movie"),
                new ActorMovie(4, 20003, "Movie3"))));
            Assertions.assertEquals(
                    Collections.singletonList(
                            "movie::TABLE t { actor_id, movie_id, movie_name } = \\\n"
                                    + "(2, 20001, 'Movie1'), \\\n(3, 20002, 'O\\'Neil\\\\Movie'), "
                                    + "\\\n(4, 20003, 'Movie3') \\\n"
                                    + "USE movie \\\nFOR re IN t \\\nMATCH (a@Actor) WHERE a.id = "
                                    + "re.actor_id \\\n"
                                    + "INSERT (a)-[@Act]->(@Movie {id: re.movie_id, name: "
                                    + "re.movie_name})"),
                    executor.getHistory());
            Assertions.assertThrows(
                    IllegalArgumentException.class,
                () -> mapper.insertBatch(Collections.emptyList()));
            Assertions.assertThrows(IllegalArgumentException.class, () -> mapper.insertBatch(null));
            Assertions.assertThrows(
                    IllegalArgumentException.class,
                () -> mapper.insertBatch(Arrays.asList((ActorMovie) null)));
            Assertions.assertEquals(1, executor.getHistory().size());
            session.getMapper(ListAliasMapper.class).insertBatch(Arrays.asList(1, 2));
            Assertions.assertEquals("movie::VALUES (1),(2)", executor.getHistory().get(1));
        }
    }

    @Test
    void shouldRenderNgqlAndMapPojo() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(Arrays.asList(row("id", 100L, "name", "Nicole", "age", 20)));

        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
            .graph("basketballplayer")
            .executor(executor)
            .addMapper(PlayerMapper.class)
            .build();

        NebulaOgmSession session = factory.openSession();
        PlayerMapper mapper = session.getMapper(PlayerMapper.class);
        Player player = mapper.findById(100L);

        Assertions.assertNotNull(player);
        Assertions.assertEquals(Long.valueOf(100), player.getId());
        Assertions.assertEquals("Nicole", player.getName());
        Assertions.assertEquals(Integer.valueOf(20), player.getAge());
        Assertions.assertEquals(
                "basketballplayer::MATCH (v@Player{id: 100}) RETURN v.id AS id, v.name AS name, "
                    + "v.age AS age",
                executor.getHistory().get(0));
        session.close();
    }

    @Test
    void shouldHandleListAndDml() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(Arrays.asList(
            row("id", 2L, "name", "Bob", "age", 30),
            row("id", 3L, "name", "Amy", "age", 19)
        ));
        executor.setNextUpdateCount(1);

        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
            .graph("basketballplayer")
            .executor(executor)
            .addMapper(PlayerMapper.class)
            .build();

        NebulaOgmSession session = factory.openSession();
        PlayerMapper mapper = session.getMapper(PlayerMapper.class);

        List<Player> players = mapper.findFollowers(100L, 2);
        int inserted = mapper.insert(101L, "Eve", 21);

        Assertions.assertEquals(2, players.size());
        Assertions.assertEquals(Long.valueOf(2), players.get(0).getId());
        Assertions.assertEquals(1, inserted);
        Assertions.assertEquals(
                "basketballplayer::MATCH (v@Player{id: 100})<-[@Follow]-(f@Player) RETURN f.id AS "
                    + "id, f.name AS name, f.age AS age LIMIT 2",
                executor.getHistory().get(0));
        Assertions.assertEquals("basketballplayer::INSERT (@Player{id: 101, name: 'Eve', age: 21})",
            executor.getHistory().get(1));
        session.close();
    }

    @Test
    void shouldPassNodeAndEdgeInsertModesToExecutor() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
            .graph("example")
            .executor(executor)
            .addMapper(PlayerMapper.class)
            .addMapper(MovieGenreMapper.class)
            .build();

        try (NebulaOgmSession session = factory.openSession()) {
            PlayerMapper player = session.getMapper(PlayerMapper.class);
            final MovieGenreMapper edges = session.getMapper(MovieGenreMapper.class);
            executor.setNextUpdateCount(1);
            Assertions.assertEquals(1, player.insert(11L, "O'Neil\\name", 10));
            executor.setNextUpdateCount(0);
            Assertions.assertEquals(0, player.insertOrIgnore(11L, "Alice", 10));
            executor.setNextUpdateCount(1);
            Assertions.assertEquals(1, player.insertOrReplace(11L, "Alice2", 10));
            Assertions.assertEquals(1, player.insertOrUpdate(11L, "Alice3", 11));
            Assertions.assertEquals(1, player.update(11L, "Alice4", 12));
            Assertions.assertEquals(1, player.delete(11L));
            Assertions.assertEquals(1, player.detachDelete(11L));
            Assertions.assertEquals(1, edges.insert(10000L, 11002L));
            Assertions.assertEquals(1, edges.insertOrIgnore(10000L, 11002L));
            Assertions.assertEquals(1, edges.insertOrReplace(10000L, 11002L));
            Assertions.assertEquals(1, edges.insertOrUpdate(10000L, 11002L));
            Assertions.assertEquals(1, edges.delete(10000L, 11002L));
        }

        Assertions.assertEquals(
                Arrays.asList(
                        "example::INSERT (@Player{id: 11, name: 'O\\'Neil\\\\name', age: 10})",
                        "example::INSERT OR IGNORE (@Player{id: 11, name: 'Alice', age: 10})",
                        "example::INSERT OR REPLACE (@Player{id: 11, name: 'Alice2', age: 10})",
                        "example::INSERT OR UPDATE (@Player{id: 11, name: 'Alice3', age: 11})",
                        "example::MATCH (v@Player{id: 11}) SET v.name = 'Alice4', v.age = 12",
                        "example::MATCH (v@Player{id: 11}) DELETE v",
                        "example::MATCH (v@Player{id: 11}) DETACH DELETE v",
                        "example::MATCH (n@Movie{id: 10000}) MATCH (m@Genre{id: 11002}) INSERT "
                            + "(n)-[@WithGenre]->(m)",
                        "example::MATCH (n@Movie{id: 10000}) MATCH (m@Genre{id: 11002}) INSERT OR "
                            + "IGNORE (n)-[@WithGenre]->(m)",
                        "example::MATCH (n@Movie{id: 10000}) MATCH (m@Genre{id: 11002}) INSERT OR "
                            + "REPLACE (n)-[@WithGenre]->(m)",
                        "example::MATCH (n@Movie{id: 10000}) MATCH (m@Genre{id: 11002}) INSERT OR "
                            + "UPDATE (n)-[@WithGenre]->(m)",
                        "example::MATCH (n@Movie{id: 10000})-[e@WithGenre]->(m@Genre{id: 11002}) "
                            + "DELETE e"),
                executor.getHistory());
    }

    @Test
    void shouldMapStatementListAndRejectMultipleSelectOneResults() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(Arrays.asList(row("id", 2L), row("id", 3L)));
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder().graph("example")
            .executor(executor).addMapper(PlayerMapper.class).build();
        try (NebulaOgmSession session = factory.openSession()) {
            Map<String, Object> params = new LinkedHashMap<String, Object>();
            params.put("id", 100L);
            params.put("limit", 2);
            List<Player> players =
                    session.selectList(PlayerMapper.class.getName() + ".findFollowers", params);
            Assertions.assertEquals(Long.valueOf(2), players.get(0).getId());
            Assertions.assertThrows(
                    IllegalStateException.class,
                () -> session.getMapper(PlayerMapper.class).findById(100L));
            Assertions.assertThrows(IllegalStateException.class, () -> session.selectOne(
                PlayerMapper.class.getName() + ".findById", Collections.singletonMap("id", 100L)));
        }
    }

    private static NebulaRow row(Object... kv) {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) {
            values.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return NebulaRow.of(values);
    }
}

