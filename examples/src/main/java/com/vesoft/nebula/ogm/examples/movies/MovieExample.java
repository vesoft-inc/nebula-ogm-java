package com.vesoft.nebula.ogm.examples.movies;

import com.vesoft.nebula.driver.graph.data.ResultSet;
import com.vesoft.nebula.driver.graph.net.NebulaClient;
import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.plugin.LoggingGqlInterceptor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Comparison;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import com.vesoft.nebula.orm.session.Page;
import com.vesoft.nebula.orm.session.RelationshipSaveMode;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

public final class MovieExample {
    private MovieExample() {
    }

    public static void main(String[] args) throws Exception {
        String host = requiredEnv("NEBULA_ADDRESS");
        String user = requiredEnv("NEBULA_USER");
        String password = requiredEnv("NEBULA_PASSWORD");

        String suffix = UUID.randomUUID().toString().replace("-", "");
        String graph = "movie_example_" + suffix;
        String graphType = "movie_example_type_" + suffix;
        String createGraphTypeGql = loadGraphTypeDdl(graphType);

        NebulaPool pool = NebulaPool.builder(host, user, password).build();
        try {
            System.out.printf("Temporary graph %s and graph type %s%n", graph, graphType);
            execute(pool, createGraphTypeGql);
            try (AutoCloseable dropType = () -> execute(pool, "DROP GRAPH TYPE " + graphType)) {
                execute(pool, "CREATE GRAPH " + graph + " TYPED " + graphType);
                try (AutoCloseable dropGraph = () -> execute(pool, "DROP GRAPH " + graph)) {
                    NebulaDriverExecutor executor = NebulaDriverExecutor.builder(pool, graph)
                            .requestTimeoutMs(10_000L)
                            .build();
                    NebulaOgmSessionFactory factory = new NebulaOrmBuilder()
                            .graph(graph)
                            .executor(executor)
                            .addInterceptor(new LoggingGqlInterceptor(500L))
                            .localCacheEnabled(true)
                            .addEntities(Person.class, Movie.class, ActingCredit.class)
                            .addMapper(MovieMapper.class)
                            .build();
                    System.out.println("Generated schema DDL preview:\n"
                            + factory.generateSchemaDdl(graphType));
                    runExample(factory);
                }
            }
            System.out.println("Temporary graph and graph type removed.");
        } finally {
            pool.close();
        }
    }

    private static void runExample(NebulaOgmSessionFactory factory) {
        Person nina = new Person(1L, "Nina Park");
        Person teo = new Person(2L, "Teo Meyer");
        Movie lighthouse = new Movie(101L, "The Last Lighthouse", 2022);
        Movie atlas = new Movie(102L, "Paper Atlas", 2024);
        nina.actIn(lighthouse, "Mara");
        teo.actIn(lighthouse, "Eli");
        nina.actIn(atlas, "June");

        try (NebulaOgmSession session = factory.openSession()) {
            // Follow the cast to both people, then follow Nina's credits to Paper Atlas.
            session.save(lighthouse);
        }

        MovieService movies = new MovieService(factory);
        System.out.printf("Total movies: %d%n", movies.countMovies());
        Movie found = movies.findMovieByTitle(lighthouse.getTitle());
        System.out.printf("Found by title: %s (%d)%n", found.getTitle(), found.getReleased());
        System.out.println("All movies:");
        movies.allMovies().forEach(movie -> System.out.println("  " + movie.getTitle()));

        // Dynamic XML mapper query (<where>/<if>/<bind>/<choose>/<include>)
        List<Movie> filtered = movies.searchMovies(
                new MovieFilter().setMinReleased(2023).setSortBy("year_desc"));
        System.out.println("Dynamic XML search (released >= 2023):");
        filtered.forEach(movie -> System.out.println("  " + movie.getTitle()));

        // Paged query with total count metadata
        Page<Movie> firstPage = movies.pagedMovies(0, 1);
        System.out.printf("Page 1 of %d (total=%d, hasNext=%s): %s%n",
                firstPage.getTotalPages(),
                firstPage.getTotalElements(),
                firstPage.hasNext(),
                firstPage.getContent().get(0).getTitle());

        String newTagline = "Some lights are worth keeping on.";
        Movie updated = movies.updateTagline(found.getTitle(), newTagline);
        Movie reloaded = movies.findMovieByTitle(updated.getTitle());
        if (!newTagline.equals(reloaded.getTagline())
                || reloaded.getCast().size() != found.getCast().size()) {
            throw new IllegalStateException("Expected the new tagline and the original cast");
        }
        System.out.println("Updated tagline: " + reloaded.getTagline());

        try (NebulaOgmSession session = factory.openSession()) {
            printQueries(session);

            Movie shallow = session.load(Movie.class, lighthouse.getId(), 0);
            Movie withCast = session.load(Movie.class, lighthouse.getId(), 1);
            Movie withFilmographies = session.load(Movie.class, lighthouse.getId(), 2);
            System.out.printf("Depth 0: %s (%d), %d credits loaded%n",
                    shallow.getTitle(), shallow.getReleased(), shallow.getCast().size());
            System.out.println("Depth 1:");
            withCast.getCast().forEach(credit -> System.out.printf("  %s as %s%n",
                    credit.getActor().getName(),
                    credit.getRole()));
            System.out.println("Depth 2:");
            withFilmographies.getCast().forEach(credit -> {
                Person actor = credit.getActor();
                String titles = actor.getCredits()
                        .stream()
                        .map(item -> item.getMovie().getTitle())
                        .sorted()
                        .collect(Collectors.joining(", "));
                System.out.printf("  %s: %s%n", actor.getName(), titles);
            });

            // Keep the edited movie in the session that loaded its cast.
            withCast.getCast()
                    .removeIf(credit -> credit.getActor().getId() == teo.getId());
            session.save(withCast, 1, RelationshipSaveMode.PRESERVE);
            ActingCredit preserved = session.loadRelationship(ActingCredit.class,
                    teo.getId(),
                    lighthouse.getId());
            System.out.printf("PRESERVE: %s still plays %s%n",
                    preserved.getActor().getName(),
                    preserved.getRole());

            session.save(withCast, 1, RelationshipSaveMode.DELETE_REMOVED);
            boolean removed = session.loadRelationship(ActingCredit.class,
                    teo.getId(),
                    lighthouse.getId()) == null;
            Person retained = session.load(Person.class, teo.getId(), 0);
            ActingCredit otherCredit = session.loadRelationship(ActingCredit.class,
                    nina.getId(),
                    atlas.getId());
            if (!removed || retained == null || otherCredit == null) {
                throw new IllegalStateException(
                        "Unexpected graph after removing Teo's acting credit");
            }
            System.out.printf("DELETE_REMOVED: credit removed. %s and %s's credit in %s remain.%n",
                    retained.getName(),
                    otherCredit.getActor().getName(),
                    otherCredit.getMovie().getTitle());
        }
    }

    private static void printQueries(NebulaOgmSession session) {
        NodeQuery people = NodeQuery.builder()
                .where(Filter.like("name", "N%"))
                .orderBy("name", Direction.ASC)
                .build();
        System.out.println("People whose name starts with N:");
        session.loadAll(Person.class, people, 0)
                .forEach(person -> System.out.println("  " + person.getName()));

        NodeQuery.Builder movies = NodeQuery.builder()
                .where(Filter.compare("released", Comparison.GTE, 2022))
                .orderBy("released", Direction.DESC)
                .orderBy("title", Direction.ASC);
        System.out.println("Movies released from 2022, one movie per page:");
        for (int page = 0; page < 2; page++) {
            for (Movie movie : session.loadAll(Movie.class, movies.page(page, 1).build(), 1)) {
                System.out.printf("  Page %d: %s (%d), %d cast credits%n",
                        page + 1, movie.getTitle(), movie.getReleased(),
                        movie.getCast().size());
            }
        }
    }

    static String loadGraphTypeDdl(String graphType) throws Exception {
        String template;
        try (InputStream input = Objects.requireNonNull(
                MovieExample.class.getResourceAsStream("/movies.gql"),
                "Missing movies.gql")) {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(input, StandardCharsets.UTF_8));
            template = reader.lines().collect(Collectors.joining("\n"));
        }
        String defaultTypeName = "movie_example_type";
        if (!template.contains(defaultTypeName)) {
            throw new IllegalStateException(
                    "Expected default graph type name " + defaultTypeName + " in movies.gql");
        }
        return template.replaceFirst("\\b" + defaultTypeName + "\\b", graphType);
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Missing required environment variable: " + name);
        }
        return value;
    }

    private static void execute(NebulaPool pool, String gql) throws Exception {
        NebulaClient client = pool.getClient();
        try {
            ResultSet result = client.execute(gql);
            if (!result.isSucceeded()) {
                throw new IllegalStateException("GQL failed (" + result.getErrorCode()
                        + "): " + result.getErrorMessage());
            }
        } finally {
            pool.returnClient(client);
        }
    }
}
