package com.vesoft.nebula.ogm.examples.quickstart;

import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal offline quickstart demonstrating annotation mappers with an in-memory executor. */
public class OrmBootstrap {

    public static void main(String[] args) {
        runDemo();
    }

    public static void runDemo() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        executor.setNextRows(Arrays.asList(row("id", 100L, "name", "Nicole", "age", 20)));

        NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                .graph("basketballplayer")
                .executor(executor)
                .addMapper(PlayerMapper.class)
                .addMapper(MovieGenreMapper.class)
                .build();

        try (NebulaOgmSession session = factory.openSession()) {
            PlayerMapper mapper = session.getMapper(PlayerMapper.class);
            Player player = mapper.findById(100L);
            System.out.println("In-memory player: " + player);

            MovieGenreMapper movieGenre = session.getMapper(MovieGenreMapper.class);
            long movieId = 10000L;
            long genreId = 11002L;
            System.out.println("Simulated insert count: " + movieGenre.insert(movieId, genreId));
            executor.setNextRows(Arrays.asList(row("total", 1L)));
            System.out.println("Simulated edge count: " + movieGenre.count(movieId, genreId));
            System.out.println("Simulated delete count: " + movieGenre.delete(movieId, genreId));
        }

        for (String gql : executor.getHistory()) {
            System.out.println("Rendered GQL: " + gql);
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
