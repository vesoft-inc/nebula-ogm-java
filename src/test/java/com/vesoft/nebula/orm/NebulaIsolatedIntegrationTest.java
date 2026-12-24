package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vesoft.nebula.driver.graph.data.ResultSet;
import com.vesoft.nebula.driver.graph.net.NebulaClient;
import com.vesoft.nebula.driver.graph.net.NebulaPool;
import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.Param;
import com.vesoft.nebula.orm.annotation.Property;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.StartNode;
import com.vesoft.nebula.orm.annotation.Transient;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.NebulaDriverExecutor;
import com.vesoft.nebula.orm.fixture.Follow;
import com.vesoft.nebula.orm.fixture.MovieGenreMapper;
import com.vesoft.nebula.orm.fixture.Player;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Comparison;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import com.vesoft.nebula.orm.session.RelationshipSaveMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "NEBULA_ADDRESS", matches = ".+")
class NebulaIsolatedIntegrationTest {
    private static final String BOOK_SCHEMA = "NODE Book (LABEL Book {isbn STRING PRIMARY KEY, "
        + "`title` STRING, pages INT64, available BOOL})";

    @Test
    void canAuthenticateAndListGraphs() throws Exception {
        NebulaPool pool = createPool();
        NebulaClient client = null;
        try {
            client = pool.getClient();
            ResultSet version = execute(client, "SHOW VERSION");
            if (version.hasNext()) {
                System.out.println("Nebula version: " + version.next().get(0).getValue());
            }
            ResultSet graphs = execute(client, "SHOW GRAPHS");
            System.out.println("Visible graph count: " + graphs.rowSize());
        } finally {
            if (client != null) {
                pool.returnClient(client);
            }
            pool.close();
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void exercisesAnnotationMapperCrudAndInsertModes() throws Exception {
        String schema =
                "NODE Player (LABEL Player {id INT64 PRIMARY KEY, name STRING, age INT64}), "
                        + "NODE Movie (LABEL Movie {id INT64 PRIMARY KEY}), "
                        + "NODE Genre (LABEL Genre {id INT64 PRIMARY KEY}), "
                        + "EDGE Follow (Player)-[:Follow]->(Player), "
                        + "EDGE WithGenre (Movie)-[:WithGenre]->(Genre)";
        withTemporaryGraph(
                schema,
            (builder, client) -> {
                execute(client, "INSERT (@Movie{id: 10000}), (@Genre{id: 11002})");
                try (NebulaOgmSession session =
                            builder.addEntity(Player.class)
                                    .addEntity(Follow.class)
                                    .addMapper(PlayerMapper.class)
                                    .addMapper(MovieGenreMapper.class)
                                    .build()
                                    .openSession()) {
                    PlayerMapper player = session.getMapper(PlayerMapper.class);
                    final MovieGenreMapper edges = session.getMapper(MovieGenreMapper.class);
                    player.insert(11, "O'Neil\\path", 10);
                    assertEquals("O'Neil\\path", player.findById(11).getName());
                    assertThrows(
                                IllegalStateException.class,
                        () -> player.insert(11, "Duplicate", 11));
                    player.insertOrIgnore(11, "Ignored", 11);
                    assertEquals("O'Neil\\path", player.findById(11).getName());
                    player.insertOrReplace(11, "Replaced", 12);
                    assertEquals("Replaced", player.findById(11).getName());
                    player.insertOrUpdate(11, "Upserted", 13);
                    assertEquals("Upserted", player.findById(11).getName());
                    player.update(11, "Updated", 14);
                    assertEquals(Integer.valueOf(14), player.findById(11).getAge());

                    player.insert(12, "Follower", 20);
                    session.save(
                                new Follow(
                                        session.load(Player.class, 12L),
                                        session.load(Player.class, 11L)));
                    assertNotNull(session.loadRelationship(Follow.class, 12L, 11L));
                    assertEquals(Long.valueOf(12), player.findFollowers(11, 10).get(0).getId());
                    assertThrows(IllegalStateException.class, () -> player.delete(11));
                    player.detachDelete(11);
                    assertNull(player.findById(11));
                    assertNull(session.loadRelationship(Follow.class, 12L, 11L));
                    player.delete(12);
                    assertNull(player.findById(12));

                    edges.insert(10000, 11002);
                    assertEquals(Long.valueOf(1), edges.count(10000, 11002));
                    edges.insertOrIgnore(10000, 11002);
                    edges.insertOrReplace(10000, 11002);
                    edges.insertOrUpdate(10000, 11002);
                    assertEquals(Long.valueOf(1), edges.count(10000, 11002));
                    edges.delete(10000, 11002);
                    assertEquals(Long.valueOf(0), edges.count(10000, 11002));
                }
            });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void persistsStringIdsAndNullablePropertiesAcrossSessions() throws Exception {
        withTemporaryGraph(BOOK_SCHEMA, (builder, client) -> {
            NebulaOgmSessionFactory factory = builder.addEntity(Book.class).build();
            Book first = new Book("书-'\\1", "中文\nO'Neil\\path", null, true);
            Book second = new Book("book-2", "Second", 240, false);
            try (NebulaOgmSession session = factory.openSession()) {
                assertNull(session.load(Book.class, first.isbn));
                assertTrue(session.loadAll(Book.class).isEmpty());
                session.save(first);
                session.save(second);
            }
            try (NebulaOgmSession session = factory.openSession()) {
                Book loaded = session.load(Book.class, first.isbn);
                assertEquals(first.isbn, loaded.isbn);
                assertEquals(first.name, loaded.name);
                assertNull(loaded.pages);
                assertTrue(loaded.available);
                assertEquals("local", loaded.localState);
                assertEquals(Integer.valueOf(240), session.load(Book.class, second.isbn).pages);

                loaded.name = null;
                loaded.pages = 123;
                loaded.available = false;
                session.save(loaded);
                Book updated = session.load(Book.class, first.isbn);
                assertNull(updated.name);
                assertEquals(Integer.valueOf(123), updated.pages);
                assertFalse(updated.available);
                assertEquals(2, session.loadAll(Book.class).size());
                session.delete(loaded);
                session.delete(loaded);
                assertNull(session.load(Book.class, first.isbn));
                assertEquals(second.isbn, session.loadAll(Book.class).get(0).isbn);
            }
        });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void loadsNodesInsertedInOneXmlMapperBatch() throws Exception {
        withTemporaryGraph(
                BOOK_SCHEMA,
            (builder, client) -> {
                NebulaOgmSessionFactory factory =
                            builder.addEntity(Book.class)
                                    .addMapper(BookMapper.class)
                                    .addMapperXml("mappers/BookMapper.xml")
                                    .build();
                try (NebulaOgmSession session = factory.openSession()) {
                    BookMapper mapper = session.getMapper(BookMapper.class);
                    assertThrows(
                                IllegalArgumentException.class,
                        () -> mapper.insertAll(Collections.emptyList()));
                    assertTrue(session.loadAll(Book.class).isEmpty());

                    mapper.insertAll(Arrays.asList("xml-1", "xml-'2"));
                    assertEquals(2, session.loadAll(Book.class).size());
                    assertTrue(session.load(Book.class, "xml-1").available);
                    Book second = session.load(Book.class, "xml-'2");
                    assertEquals("xml-'2", second.isbn);
                    assertNull(second.pages);
                    session.delete(second);
                    assertEquals("xml-1", session.loadAll(Book.class).get(0).isbn);
                }
            });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void upsertsDirectedRelationshipPropertiesAndPreservesEndpoints() throws Exception {
        String schema =
                "NODE Player (LABEL Player {id INT64 PRIMARY KEY, name STRING, age INT64}), "
                        + "EDGE Rated (Player)-[:Rated {score INT64, note STRING}]->(Player)";
        withTemporaryGraph(schema, (builder, client) -> {
            NebulaOgmSessionFactory factory = builder.addEntity(Player.class).addEntity(Rated.class)
                .addMapper(PlayerMapper.class).build();
            Player source = player(20L, "Source");
            Player target = player(21L, "Target");
            try (NebulaOgmSession session = factory.openSession()) {
                session.getMapper(PlayerMapper.class).insert(20, source.getName(), source.getAge());
                session.save(new Rated(source, target, 3, "missing endpoint"));
                assertNull(session.load(Player.class, target.getId()));
                assertNull(session.loadRelationship(Rated.class, source.getId(), target.getId()));
                session.save(target);
                session.save(new Rated(source, target, 5, "初次"));
                session.save(new Rated(target, source, 2, "reverse"));
            }
            try (NebulaOgmSession session = factory.openSession()) {
                Rated forward = session.loadRelationship(Rated.class, 20L, 21L);
                assertEquals("Source", forward.source.getName());
                assertEquals("Target", forward.target.getName());
                assertEquals(5, forward.score);
                assertEquals("初次", forward.note);
                forward.score = 7;
                forward.note = null;
                session.save(forward);

                Rated updated = session.loadRelationship(Rated.class, 20L, 21L);
                assertEquals(7, updated.score);
                assertNull(updated.note);
                assertThrows(IllegalStateException.class, () -> session.delete(source));
                assertNotNull(session.load(Player.class, 20L));
                assertNotNull(session.loadRelationship(Rated.class, 20L, 21L));

                session.delete(updated);
                assertNull(session.loadRelationship(Rated.class, 20L, 21L));
                Rated reverse = session.loadRelationship(Rated.class, 21L, 20L);
                assertEquals(2, reverse.score);
                assertEquals("reverse", reverse.note);
                assertEquals(2, session.loadAll(Player.class).size());
                session.delete(reverse);
                session.delete(source);
                session.delete(target);
                assertTrue(session.loadAll(Player.class).isEmpty());
            }
        });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void cascadesAndLoadsAReachableGraphAtEachDepth() throws Exception {
        String schema = "NODE Member (LABEL Member {id INT64 PRIMARY KEY, name STRING}), "
            + "EDGE Knows (Member)-[:Knows]->(Member), EDGE Mentors (Member)-[:Mentors]->(Member)";
        withTemporaryGraph(schema, (builder, client) -> {
            NebulaOgmSessionFactory factory = builder.addEntity(Member.class).build();
            Member root = new Member(1L, "Root");
            Member left = new Member(2L, "Left");
            Member right = new Member(3L, "Right");
            Member shared = new Member(4L, "Shared");
            final Member incoming = new Member(5L, "Incoming only");
            root.knows.addAll(Arrays.asList(left, right));
            left.knows.add(shared);
            right.knows.add(shared);
            shared.knows.add(left);
            shared.mentor = shared;
            shared.knownBy.add(incoming);
            left.knownBy.add(root);
            try (NebulaOgmSession session = factory.openSession()) {
                session.save(root, 0);
                assertEquals(1, session.loadAll(Member.class, 0).size());
                assertTrue(session.load(Member.class, 1L, 1).knows.isEmpty());

                session.save(root, 1);
                Member firstHop = session.load(Member.class, 1L, 1);
                assertEquals(2, firstHop.knows.size());
                assertTrue(member(firstHop.knows, 2L).knows.isEmpty());
                assertNull(session.load(Member.class, 4L, 0));

                session.save(root);
                shared.name = "Updated";
                session.save(root, -1);
            }

            try (NebulaOgmSession session = factory.openSession()) {
                assertNull(session.load(Member.class, 99L, -1));
                assertTrue(session.load(Member.class, 1L, 0).knows.isEmpty());
                Member shallow = session.load(Member.class, 1L);
                assertEquals(2, shallow.knows.size());
                assertTrue(member(shallow.knows, 2L).knows.isEmpty());

                Member twoHops = session.load(Member.class, 1L, 2);
                Member leftLoaded = member(twoHops.knows, 2L);
                Member sharedLoaded = member(leftLoaded.knows, 4L);
                assertSame(sharedLoaded, member(member(twoHops.knows, 3L).knows, 4L));
                assertSame(twoHops, member(leftLoaded.knownBy, 1L));
                assertEquals("Updated", sharedLoaded.name);
                assertNull(sharedLoaded.mentor);
                assertTrue(sharedLoaded.knownBy.isEmpty());

                Member unlimited = session.load(Member.class, 1L, -1);
                Member cycleNode = member(member(unlimited.knows, 2L).knows, 4L);
                assertSame(member(unlimited.knows, 2L), member(cycleNode.knows, 2L));
                assertSame(cycleNode, cycleNode.mentor);
                Member linkedFrom = member(cycleNode.knownBy, 5L);
                assertSame(cycleNode, member(linkedFrom.knows, 4L));

                List<Member> all = session.loadAll(Member.class, 1);
                assertEquals(5, all.size());
                assertSame(member(all, 2L), member(member(all, 1L).knows, 2L));

                NodeQuery lastMember = NodeQuery.builder().orderBy("id", Direction.DESC)
                    .page(0, 1).build();
                List<Member> page = session.loadAll(Member.class, lastMember, 1);
                assertEquals(1, page.size());
                assertEquals(5L, page.get(0).id);
                assertEquals(4L, member(page.get(0).knows, 4L).id);
            }
        });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void cascadesRichEdgesAndReusesThemOnBothEndpoints() throws Exception {
        String schema = "NODE Writer (LABEL Writer {id INT64 PRIMARY KEY}), "
            + "NODE Article (LABEL Article {id INT64 PRIMARY KEY}), "
            + "EDGE Wrote (Writer)-[:Wrote {credit STRING}]->(Article)";
        withTemporaryGraph(
                schema,
            (builder, client) -> {
                NebulaOgmSessionFactory factory =
                            builder.addEntity(Writer.class)
                                    .addEntity(Article.class)
                                    .addEntity(Contribution.class)
                                    .build();
                Writer writer = new Writer(11L);
                Article article = new Article(21L);
                Contribution contribution = new Contribution(writer, article, "Author");
                writer.contributions.add(contribution);
                article.contribution = contribution;
                try (NebulaOgmSession session = factory.openSession()) {
                    session.save(writer, 1);
                    Contribution stored =
                                session.loadRelationship(Contribution.class, 11L, 21L);
                    assertEquals("Author", stored.credit);
                    assertTrue(stored.writer.contributions.isEmpty());
                    assertNull(stored.article.contribution);

                    contribution.credit = "Editor";
                    session.save(article);
                    session.save(
                                new Contribution(new Writer(12L), new Article(22L), "Reviewer"), 1);
                }
                try (NebulaOgmSession session = factory.openSession()) {
                    Writer root = session.load(Writer.class, 11L, 2);
                    assertEquals(1, root.contributions.size());
                    Contribution loaded = root.contributions.get(0);
                    assertSame(root, loaded.writer);
                    assertSame(loaded, loaded.article.contribution);
                    assertEquals("Editor", loaded.credit);
                    Contribution edgeRoot =
                                session.loadRelationship(Contribution.class, 11L, 21L, 1);
                    assertSame(edgeRoot, edgeRoot.writer.contributions.get(0));
                    assertSame(edgeRoot, edgeRoot.article.contribution);
                    assertEquals(
                                "Reviewer",
                                session.loadRelationship(Contribution.class, 12L, 22L).credit);
                }
            });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void preservesOrDeletesOnlyEdgesRemovedFromLoadedCollections() throws Exception {
        String schema = "NODE Member (LABEL Member {id INT64 PRIMARY KEY, name STRING}), "
            + "EDGE Knows (Member)-[:Knows]->(Member), EDGE Mentors (Member)-[:Mentors]->(Member)";
        withTemporaryGraph(
                schema,
            (builder, client) -> {
                NebulaOgmSessionFactory factory = builder.addEntity(Member.class).build();
                Member root = new Member(1L, "Root");
                Member removed = new Member(2L, "Removed");
                Member kept = new Member(3L, "Kept");
                Member deeper = new Member(4L, "Deeper");
                root.knows.addAll(Arrays.asList(removed, kept));
                removed.knows.add(root);
                kept.knows.add(deeper);
                try (NebulaOgmSession seed = factory.openSession()) {
                    seed.save(root);
                }

                try (NebulaOgmSession session = factory.openSession();
                            NebulaOgmSession verifier = factory.openSession()) {
                    Member loaded = session.load(Member.class, 1L, 1);
                    assertTrue(member(loaded.knows, 3L).knows.isEmpty());
                    assertTrue(loaded.knows.removeIf(target -> target.id == 2L));
                    execute(
                                client,
                                "MATCH (a@Member{id: 1}), (b@Member{id: 4}) INSERT "
                                    + "(a)-[@Knows]->(b)");

                    session.save(loaded, RelationshipSaveMode.PRESERVE);
                    assertEquals(2L, member(verifier.load(Member.class, 1L).knows, 2L).id);
                    session.save(loaded, 0, RelationshipSaveMode.DELETE_REMOVED);
                    assertEquals(2L, member(verifier.load(Member.class, 1L).knows, 2L).id);
                    try (NebulaOgmSession other = factory.openSession()) {
                        other.save(loaded, RelationshipSaveMode.DELETE_REMOVED);
                    }
                    assertEquals(2L, member(verifier.load(Member.class, 1L).knows, 2L).id);

                    session.save(loaded, RelationshipSaveMode.DELETE_REMOVED);
                    Member fresh = verifier.load(Member.class, 1L, 2);
                    assertEquals(2, fresh.knows.size());
                    assertEquals(3L, member(fresh.knows, 3L).id);
                    assertEquals(4L, member(fresh.knows, 4L).id);
                    assertEquals(4L, member(member(fresh.knows, 3L).knows, 4L).id);
                    assertEquals(2L, member(fresh.knownBy, 2L).id);
                    assertEquals("Removed", verifier.load(Member.class, 2L, 0).name);

                    Member shallow = session.load(Member.class, 1L, 0);
                    session.save(shallow, RelationshipSaveMode.DELETE_REMOVED);
                    assertEquals(2, verifier.load(Member.class, 1L, 1).knows.size());

                    Member expanded = session.load(Member.class, 1L, 2);
                    Member mirrored = member(expanded.knows, 3L);
                    assertSame(expanded, member(mirrored.knownBy, 1L));
                    expanded.knows.remove(mirrored);
                    session.save(expanded, RelationshipSaveMode.DELETE_REMOVED);
                    assertTrue(mirrored.knownBy.isEmpty());
                    List<Member> remaining = verifier.load(Member.class, 1L).knows;
                    assertEquals(1, remaining.size());
                    assertEquals(4L, remaining.get(0).id);
                    assertEquals(4L, verifier.load(Member.class, 3L).knows.get(0).id);
                }
            });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void synchronizesRichEdgesFromEitherSideAndTracksNewEdges() throws Exception {
        String schema = "NODE Writer (LABEL Writer {id INT64 PRIMARY KEY}), "
            + "NODE Article (LABEL Article {id INT64 PRIMARY KEY}), "
            + "EDGE Wrote (Writer)-[:Wrote {credit STRING}]->(Article)";
        withTemporaryGraph(
                schema,
            (builder, client) -> {
                NebulaOgmSessionFactory factory =
                            builder.addEntity(Writer.class)
                                    .addEntity(Article.class)
                                    .addEntity(Contribution.class)
                                    .build();
                Writer initial = new Writer(11L);
                Article first = new Article(21L);
                Article second = new Article(22L);
                initial.contributions.add(new Contribution(initial, first, "Author"));
                initial.contributions.add(new Contribution(initial, second, "Editor"));
                try (NebulaOgmSession session = factory.openSession()) {
                    session.save(initial);
                    Writer loaded = session.load(Writer.class, 11L, 2);
                    Contribution removedEdge =
                                loaded.contributions
                                        .stream()
                                        .filter(edge -> edge.article.id == 21L)
                                        .findFirst()
                                        .get();
                    Article removedArticle = removedEdge.article;
                    assertSame(removedEdge, removedArticle.contribution);
                    assertTrue(loaded.contributions.remove(removedEdge));

                    session.save(loaded, 1, RelationshipSaveMode.DELETE_REMOVED);
                    assertNull(session.loadRelationship(Contribution.class, 11L, 21L));
                    assertNull(removedArticle.contribution);
                    assertNotNull(session.load(Article.class, 21L, 0));
                    assertEquals(
                                "Editor",
                                session.loadRelationship(Contribution.class, 11L, 22L).credit);
                    session.save(removedArticle);
                    assertNull(session.loadRelationship(Contribution.class, 11L, 21L));

                    loaded.contributions.add(removedEdge);
                    session.save(loaded);
                    assertEquals(
                                "Author",
                                session.loadRelationship(Contribution.class, 11L, 21L).credit);
                    assertTrue(loaded.contributions.remove(removedEdge));
                    session.save(loaded, RelationshipSaveMode.DELETE_REMOVED);
                    assertNull(session.loadRelationship(Contribution.class, 11L, 21L));

                    Article loadedSecond = session.load(Article.class, 22L, 2);
                    final Writer inverse = loadedSecond.contribution.writer;
                    loadedSecond.contribution = null;
                    session.save(loadedSecond, RelationshipSaveMode.DELETE_REMOVED);
                    assertNull(session.loadRelationship(Contribution.class, 11L, 22L));
                    assertTrue(inverse.contributions.isEmpty());
                    assertTrue(loaded.contributions.isEmpty());
                    assertNotNull(session.load(Writer.class, 11L, 0));
                    assertNotNull(session.load(Article.class, 22L, 0));
                }
            });
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "NEBULA_ISOLATED_TEST", matches = "true")
    void filtersSortsAndPagesMappedNodeProperties() throws Exception {
        withTemporaryGraph(BOOK_SCHEMA, (builder, client) -> {
            try (NebulaOgmSession session = builder.addEntity(Book.class).build().openSession()) {
                session.save(new Book("bk-a", "Aurora", 200, true));
                session.save(new Book("bk-b", "O'Neil", 200, true));
                session.save(new Book("bk-c", "Comet", 150, true));
                session.save(new Book("bk-d", null, 200, true));
                session.save(new Book("bk-e", "Atlas", 250, false));
                session.save(new Book("bk-f", "Empty", null, true));

                Filter filter = Filter.and(Filter.compare("available", Comparison.EQ, true),
                    Filter.or(Filter.and(Filter.compare("pages", Comparison.GTE, 150),
                        Filter.isNotNull("name")), Filter.isNull("title")));
                NodeQuery.Builder query = NodeQuery.builder().where(filter)
                    .orderBy("pages", Direction.DESC);
                assertEquals(Arrays.asList("bk-a", "bk-b"),
                    bookIds(session, query.page(0, 2).build()));
                assertEquals(Arrays.asList("bk-d", "bk-c"),
                    bookIds(session, query.page(1, 2).build()));
                assertTrue(bookIds(session, query.page(2, 2).build()).isEmpty());

                NodeQuery sorted = NodeQuery.builder().where(Filter.in("isbn",
                    Arrays.asList("bk-a", "bk-b", "bk-c")))
                    .orderBy("pages", Direction.DESC).orderBy("isbn", Direction.DESC).build();
                assertEquals(Arrays.asList("bk-b", "bk-a", "bk-c"), bookIds(session, sorted));
                assertEquals(Arrays.asList("bk-a", "bk-e"), bookIds(session, NodeQuery.builder()
                    .where(Filter.like("title", "A%")).page(0, 2).build()));
                assertEquals(Collections.singletonList("bk-b"), bookIds(session, NodeQuery.builder()
                    .where(Filter.compare("name", Comparison.EQ, "O'Neil")).build()));
                assertTrue(bookIds(session, NodeQuery.builder()
                    .where(Filter.in("isbn", Collections.emptyList())).build()).isEmpty());
            }
        });
    }

    private static List<String> bookIds(NebulaOgmSession session, NodeQuery query) {
        return session.loadAll(Book.class, query, 0).stream()
            .map(book -> book.isbn)
            .collect(Collectors.toList());
    }

    private static Member member(Iterable<Member> members, long id) {
        for (Member member : members) {
            if (member.id == id) {
                return member;
            }
        }
        throw new AssertionError("Member not loaded: " + id);
    }

    private static Player player(long id, String name) {
        Player player = new Player();
        player.setId(id);
        player.setName(name);
        player.setAge(20);
        return player;
    }

    private static void withTemporaryGraph(String schema, GraphTest test) throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        String graph = "orm_it_" + suffix;
        String type = "orm_type_" + suffix;
        System.out.println("Isolated test objects: graph=" + graph + ", graph type=" + type);
        NebulaPool pool = createPool();
        try (AutoCloseable closePool = pool::close) {
            NebulaClient client = pool.getClient();
            try (AutoCloseable returnClient = () -> pool.returnClient(client)) {
                execute(client, "CREATE GRAPH TYPE " + type + " AS { " + schema + " }");
                try (AutoCloseable dropType = () -> execute(client, "DROP GRAPH TYPE " + type)) {
                    execute(client, "CREATE GRAPH " + graph + " TYPED " + type);
                    try (AutoCloseable dropGraph = () -> execute(client, "DROP GRAPH " + graph)) {
                        execute(client, "SESSION SET GRAPH \"" + graph + "\"");
                        NebulaOrmBuilder builder = new NebulaOrmBuilder().graph(graph)
                            .executor(new NebulaDriverExecutor(pool, graph));
                        test.run(builder, client);
                    }
                }
            }
        }
    }

    @FunctionalInterface
    private interface GraphTest {
        void run(NebulaOrmBuilder builder, NebulaClient client) throws Exception;
    }

    @Mapper
    interface BookMapper {
        int insertAll(@Param("isbns") List<String> isbns);
    }

    @NodeEntity
    private static class Book {
        @Id
        private String isbn;
        @Property("title")
        private String name;
        private Integer pages;
        private boolean available;
        @Transient
        private String localState = "local";

        private Book() {
        }

        private Book(String isbn, String name, Integer pages, boolean available) {
            this.isbn = isbn;
            this.name = name;
            this.pages = pages;
            this.available = available;
        }
    }

    @RelationshipEntity
    private static class Rated {
        @StartNode
        private Player source;
        @EndNode
        private Player target;
        private int score;
        private String note;

        private Rated() {
        }

        private Rated(Player source, Player target, int score, String note) {
            this.source = source;
            this.target = target;
            this.score = score;
            this.note = note;
        }
    }

    @NodeEntity
    private static class Member {
        @Id
        private Long id;
        private String name;
        @Relationship(type = "Knows")
        private List<Member> knows = new ArrayList<>();
        @Relationship(type = "Knows", direction = Relationship.Direction.INCOMING)
        private Set<Member> knownBy = new LinkedHashSet<>();
        @Relationship(type = "Mentors")
        private Member mentor;

        private Member() {
        }

        private Member(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    @NodeEntity
    private static class Writer {
        @Id
        private Long id;
        @Relationship
        private List<Contribution> contributions = new ArrayList<>();

        private Writer() {
        }

        private Writer(long id) {
            this.id = id;
        }
    }

    @NodeEntity
    private static class Article {
        @Id
        private Long id;
        @Relationship(direction = Relationship.Direction.INCOMING)
        private Contribution contribution;

        private Article() {
        }

        private Article(long id) {
            this.id = id;
        }
    }

    @RelationshipEntity("Wrote")
    private static class Contribution {
        @StartNode
        private Writer writer;
        @EndNode
        private Article article;
        private String credit;

        private Contribution() {
        }

        private Contribution(Writer writer, Article article, String credit) {
            this.writer = writer;
            this.article = article;
            this.credit = credit;
        }
    }

    private static NebulaPool createPool() throws Exception {
        return NebulaPool.builder(required("NEBULA_ADDRESS"), required("NEBULA_USER"),
            required("NEBULA_PASSWORD")).withMaxClientSize(2).build();
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException("Missing environment variable: " + name);
        }
        return value;
    }

    private static ResultSet execute(NebulaClient client, String gql) throws Exception {
        ResultSet result = client.execute(gql);
        if (!result.isSucceeded()) {
            throw new IllegalStateException(
                    "GQL failed (" + result.getErrorCode() + "): " + result.getErrorMessage());
        }
        return result;
    }
}
