package com.vesoft.nebula.ogm.examples.quickstart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class MovieGenreExampleTest {
    @Test
    void dispatchesExplicitOperations() {
        MovieGenreMapper mapper = mock(MovieGenreMapper.class);
        when(mapper.count(10000L, 11002L)).thenReturn(2L);
        when(mapper.insert(10000L, 11002L)).thenReturn(1);
        when(mapper.insertOrIgnore(10000L, 11002L)).thenReturn(0);
        when(mapper.insertOrReplace(10000L, 11002L)).thenReturn(1);
        when(mapper.insertOrUpdate(10000L, 11002L)).thenReturn(1);
        when(mapper.delete(10000L, 11002L)).thenReturn(1);

        assertEquals(
                2L,
                MovieGenreExample.execute(
                        mapper, MovieGenreExample.Action.parse("count"), 10000L, 11002L));
        assertEquals(
                1,
                MovieGenreExample.execute(
                        mapper, MovieGenreExample.Action.parse("insert"), 10000L, 11002L));
        assertEquals(
                0,
                MovieGenreExample.execute(
                        mapper,
                        MovieGenreExample.Action.parse("insert-or-ignore"),
                        10000L,
                        11002L));
        assertEquals(
                1,
                MovieGenreExample.execute(
                        mapper,
                        MovieGenreExample.Action.parse("insert-or-replace"),
                        10000L,
                        11002L));
        assertEquals(
                1,
                MovieGenreExample.execute(
                        mapper,
                        MovieGenreExample.Action.parse("insert-or-update"),
                        10000L,
                        11002L));
        assertEquals(
                1,
                MovieGenreExample.execute(
                        mapper, MovieGenreExample.Action.parse("delete"), 10000L, 11002L));
        assertThrows(IllegalArgumentException.class, () -> MovieGenreExample.Action.parse("drop"));
        assertThrows(IllegalArgumentException.class, () -> MovieGenreExample.main(new String[0]));
    }

    @Test
    void inMemoryDemoShowsMovieGenreOperations() throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (PrintStream captured = new PrintStream(output, true, "UTF-8")) {
            System.setOut(captured);
            OrmBootstrap.runDemo();
        } finally {
            System.setOut(original);
        }
        String text = output.toString("UTF-8");
        assertTrue(text.contains("Simulated insert count: 1"));
        assertTrue(text.contains("Simulated edge count: 1"));
        assertTrue(text.contains("Simulated delete count: 1"));
        assertTrue(text.contains("INSERT (n)-[@WithGenre]->(m)"));
        assertTrue(text.contains("RETURN count(e) AS total"));
        assertTrue(text.contains("DELETE e"));
    }

    @Test
    void rendersActorMovieBatchInsertXmlMapper() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextUpdateCount(2);
        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                .graph("movie")
                .executor(executor)
                .addMapper(ActorMovieMapper.class)
                .build();
        try (NebulaOgmSession session = factory.openSession()) {
            int count = session.getMapper(ActorMovieMapper.class).insertBatch(Arrays.asList(
                    new ActorMovie(2, 20001, "Movie1"),
                    new ActorMovie(3, 20002, "Movie2")));
            assertEquals(2, count);
        }
        assertTrue(executor.getHistory().get(0).contains("TABLE t { actor_id, movie_id, movie_name }"));
        assertTrue(executor.getHistory().get(0).contains("(2, 20001, 'Movie1')"));
    }
}
