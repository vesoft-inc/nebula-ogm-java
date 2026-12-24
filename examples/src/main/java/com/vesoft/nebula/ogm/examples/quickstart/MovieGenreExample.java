package com.vesoft.nebula.ogm.examples.quickstart;

import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import java.util.Locale;
import java.util.Map;

/** Example using an existing graph and existing Movie and Genre endpoints. */
public final class MovieGenreExample {
    private MovieGenreExample() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            throw new IllegalArgumentException(
                    "Usage: <count|insert|insert-or-ignore|insert-or-replace|insert-or-update|"
                            + "delete> <movieId> <genreId>");
        }
        Action action = Action.parse(args[0]);
        long movieId = Long.parseLong(args[1]);
        long genreId = Long.parseLong(args[2]);
        Map<String, String> env = System.getenv();
        String graph = required(env, "NEBULA_GRAPH");
        NebulaPool pool = NebulaPool.builder(required(env, "NEBULA_ADDRESS"),
                required(env, "NEBULA_USER"), required(env, "NEBULA_PASSWORD")).build();
        try {
            NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                    .graph(graph)
                    .executor(new NebulaDriverExecutor(pool, graph))
                    .addMapper(MovieGenreMapper.class)
                    .build();
            try (NebulaOgmSession session = factory.openSession()) {
                MovieGenreMapper mapper = session.getMapper(MovieGenreMapper.class);
                Number result = execute(mapper, action, movieId, genreId);
                System.out.println("Operation " + args[0] + ", result: " + result);
            }
        } finally {
            pool.close();
        }
    }

    static Number execute(MovieGenreMapper mapper, Action action, long movieId, long genreId) {
        switch (action) {
            case COUNT:
                return mapper.count(movieId, genreId);
            case INSERT:
                return mapper.insert(movieId, genreId);
            case INSERT_OR_IGNORE:
                return mapper.insertOrIgnore(movieId, genreId);
            case INSERT_OR_REPLACE:
                return mapper.insertOrReplace(movieId, genreId);
            case INSERT_OR_UPDATE:
                return mapper.insertOrUpdate(movieId, genreId);
            case DELETE:
                return mapper.delete(movieId, genreId);
            default:
                throw new IllegalArgumentException("Unsupported operation: " + action);
        }
    }

    private static String required(Map<String, String> env, String name) {
        String value = env.get(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Missing environment variable: " + name);
        }
        return value;
    }

    enum Action {
        COUNT,
        INSERT,
        INSERT_OR_IGNORE,
        INSERT_OR_REPLACE,
        INSERT_OR_UPDATE,
        DELETE;

        static Action parse(String value) {
            try {
                return valueOf(value.replace('-', '_').toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Unsupported operation: " + value, e);
            }
        }
    }
}
