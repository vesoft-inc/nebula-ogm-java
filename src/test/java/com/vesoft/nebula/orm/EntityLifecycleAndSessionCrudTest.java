package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vesoft.nebula.orm.annotation.GeneratedValue;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.PostLoad;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.annotation.Transient;
import com.vesoft.nebula.orm.annotation.Version;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.event.OgmEvent;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.exception.OptimisticLockingException;
import com.vesoft.nebula.orm.executor.GqlExecutor;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.fixture.Player;
import com.vesoft.nebula.orm.fixture.PlayerMapper;
import com.vesoft.nebula.orm.id.IdStrategy;
import com.vesoft.nebula.orm.id.SnowflakeIdStrategy;
import com.vesoft.nebula.orm.id.UuidStrategy;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import com.vesoft.nebula.orm.session.Page;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class EntityLifecycleAndSessionCrudTest {

    static class SequenceIdStrategy implements IdStrategy {
        private final AtomicLong seq;

        SequenceIdStrategy(long start) {
            this.seq = new AtomicLong(start);
        }

        @Override
        public Long generateId(Object entity) {
            return seq.getAndIncrement();
        }
    }

    @NodeEntity("Document")
    static class VersionedDoc {
        @Id
        @GeneratedValue(strategy = UuidStrategy.class)
        String id;
        String title;
        String auditNote;
        @Version
        Long version;
        @Transient
        boolean postLoaded;
        @Relationship(type = "References")
        List<VersionedDoc> refs = new ArrayList<>();

        @PostLoad
        void onPostLoad() {
            postLoaded = true;
        }
    }

    @NodeEntity("EventNode")
    static class SnowflakeNode {
        @Id
        @GeneratedValue(strategy = SnowflakeIdStrategy.class)
        Long id;
        String label;
    }

    @NodeEntity("SeqNode")
    static class CustomSeqNode {
        @Id
        @GeneratedValue(strategy = SequenceIdStrategy.class)
        Long id;
        String name;
    }

    @Test
    void generatesIdsAndEnforcesOptimisticLockingWithLifecycleEvents() {
        InMemoryGqlExecutor executor = new InMemoryGqlExecutor();
        List<String> events = new ArrayList<>();
        OgmEventListener listener = new RecordingListener(events);

        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder()
                        .graph("docs")
                        .executor(executor)
                        .addEventListener(listener)
                        .addIdStrategy(new SequenceIdStrategy(1000L))
                        .addEntities(VersionedDoc.class, SnowflakeNode.class, CustomSeqNode.class)
                        .build();

        try (NebulaOgmSession session = factory.openSession()) {
            // 1. UUID auto-generation + initial @Version = 0 INSERT + PRE/POST_SAVE
            VersionedDoc doc = new VersionedDoc();
            doc.title = "Spec v1";
            executor.setNextUpdateCount(1);
            assertEquals(1, session.save(doc));
            assertNotNull(doc.id);
            assertEquals(Long.valueOf(0L), doc.version);
            assertEquals("audited", doc.auditNote);
            assertEquals(Arrays.asList("PRE_SAVE", "POST_SAVE"), events);
            String insertGql = executor.getHistory().get(0);
            assertTrue(insertGql.startsWith("docs::INSERT (@`Document`{"), insertGql);
            assertTrue(insertGql.contains("`version`: 0"), insertGql);
            assertTrue(insertGql.contains("`auditNote`: 'audited'"), insertGql);

            // 2. Subsequent save uses conditional WHERE n.version = 0 SET ..., version = 1
            doc.title = "Spec v2";
            assertEquals(1, session.save(doc));
            assertEquals(Long.valueOf(1L), doc.version);
            String updateGql = executor.getHistory().get(1);
            assertTrue(updateGql.contains("WHERE n.`version` = 0 SET "), updateGql);
            assertTrue(updateGql.contains("n.`version` = 1"), updateGql);
            assertTrue(updateGql.contains("n.`title` = 'Spec v2'"), updateGql);

            // 3. Conflict (affected == 0) throws OptimisticLockingException & keeps version = 1
            executor.setNextUpdateCount(0);
            OptimisticLockingException conflict =
                    assertThrows(OptimisticLockingException.class, () -> session.save(doc));
            assertEquals(VersionedDoc.class, conflict.getEntityType());
            assertEquals(doc.id, conflict.getEntityId());
            assertEquals(Long.valueOf(1L), conflict.getExpectedVersion());
            assertEquals(Long.valueOf(1L), doc.version);

            // 4. @PostLoad fires after hydration
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("n0", "audited"); // auditNote
            row.put("n1", doc.id); // id
            row.put("n2", "Spec v2"); // title
            row.put("n3", 1L); // version
            executor.setNextRows(Collections.singletonList(NebulaRow.of(row)));
            VersionedDoc loaded = session.load(VersionedDoc.class, doc.id, 0);
            assertTrue(loaded.postLoaded);
            assertEquals(Long.valueOf(1L), loaded.version);

            // 5. Snowflake & custom stateful IdStrategy
            executor.setNextUpdateCount(1);
            SnowflakeNode s1 = new SnowflakeNode();
            SnowflakeNode s2 = new SnowflakeNode();
            session.saveAll(Arrays.asList(s1, s2));
            assertNotNull(s1.id);
            assertNotNull(s2.id);
            assertTrue(s2.id > s1.id);

            CustomSeqNode c1 = new CustomSeqNode();
            CustomSeqNode c2 = new CustomSeqNode();
            session.saveAll(Arrays.asList(c1, c2));
            assertEquals(Long.valueOf(1000L), c1.id);
            assertEquals(Long.valueOf(1001L), c2.id);

            // 6. detachDelete fires PRE_DELETE / POST_DELETE and renders DETACH DELETE
            events.clear();
            assertEquals(1, session.detachDelete(doc));
            assertEquals(Arrays.asList("PRE_DELETE", "POST_DELETE"), events);
            assertEquals(
                    "docs::MATCH (n@`Document`{`id`: '" + doc.id + "'}) DETACH DELETE n",
                    executor.getHistory().get(executor.getHistory().size() - 1));
        }
    }

    @Test
    void supportsCompleteSessionCrudPagingAdHocQueriesAndPackageScanning() {
        GqlExecutor mockExecutor = mock(GqlExecutor.class);
        NebulaOgmSessionFactory factory =
                new NebulaOrmBuilder()
                        .graph("sports")
                        .executor(mockExecutor)
                        .scanEntities("com.vesoft.nebula.orm.fixture")
                        .scanMappers("com.vesoft.nebula.orm.fixture")
                        .build();

        try (NebulaOgmSession session = factory.openSession()) {
            // Package scan found Player and PlayerMapper
            assertNotNull(session.getMapper(PlayerMapper.class));

            // Empty loadAllByIds does not hit DB
            assertTrue(session.loadAllByIds(Player.class, Collections.emptyList()).isEmpty());
            verifyNoInteractions(mockExecutor);

            // loadAllByIds generates IN predicate
            Map<String, Object> p1 = playerRow(1L, "Alice", 25);
            Map<String, Object> p2 = playerRow(2L, "Bob", 30);
            when(mockExecutor.query(
                            eq("sports"),
                            eq(
                                    "MATCH (n@`Player`) WHERE n.`id` IN [1, 2] "
                                            + "RETURN n.`age` AS n0, n.`id` AS n1, "
                                            + "n.`name` AS n2")))
                    .thenReturn(Arrays.asList(NebulaRow.of(p1), NebulaRow.of(p2)));
            List<Player> byIds = session.loadAllByIds(Player.class, Arrays.asList(1L, 2L), 0);
            assertEquals(2, byIds.size());
            assertEquals("Alice", byIds.get(0).getName());

            // count, existsById, loadPage
            NodeQuery pagedQuery =
                    NodeQuery.builder()
                            .where(
                                    Filter.and(
                                            Filter.between("age", 20, 35),
                                            Filter.startsWith("name", "A"),
                                            Filter.not(Filter.contains("name", "Z"))))
                            .orderBy("age", Direction.DESC)
                            .page(0, 2)
                            .build();
            when(mockExecutor.query(
                            eq("sports"),
                            eq(
                                    "MATCH (n@`Player`) WHERE ((n.`age` >= 20 AND n.`age` <= 35)"
                                            + " AND n.`name` LIKE 'A%' AND NOT"
                                            + " (contains(n.`name`, 'Z'))) RETURN n.`age` AS n0,"
                                            + " n.`id` AS n1, n.`name` AS n2 ORDER BY n0 DESC,"
                                            + " n1 ASC OFFSET 0 LIMIT 2")))
                    .thenReturn(Collections.singletonList(NebulaRow.of(p1)));
            when(mockExecutor.query(
                            eq("sports"),
                            eq(
                                    "MATCH (n@`Player`) WHERE ((n.`age` >= 20 AND n.`age` <= 35)"
                                            + " AND n.`name` LIKE 'A%' AND NOT"
                                            + " (contains(n.`name`, 'Z'))) RETURN count(n) AS"
                                            + " total")))
                    .thenReturn(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("total", 5L))));

            Page<Player> page = session.loadPage(Player.class, pagedQuery, 0);
            assertEquals(1, page.getContent().size());
            assertEquals(5L, page.getTotalElements());
            assertEquals(3L, page.getTotalPages());
            assertTrue(page.hasNext());
            assertFalse(page.hasPrevious());

            // startsWith / endsWith escape LIKE wildcards (%, _, \) per NebulaGraph 5.x GQL
            NodeQuery escapedLike =
                    NodeQuery.builder()
                            .where(
                                    Filter.and(
                                            Filter.startsWith("name", "50%_a\\b"),
                                            Filter.endsWith("name", "x_y%")))
                            .build();
            when(mockExecutor.query(
                            eq("sports"),
                            eq(
                                    "MATCH (n@`Player`) WHERE (n.`name` LIKE"
                                            + " '50\\\\%\\\\_a\\\\\\\\b%' AND n.`name` LIKE"
                                            + " '%x\\\\_y\\\\%') RETURN count(n) AS total")))
                    .thenReturn(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("total", 1L))));
            assertEquals(1L, session.count(Player.class, escapedLike));

            when(mockExecutor.query(
                            eq("sports"),
                            eq("MATCH (n@`Player`{`id`: 1}) RETURN count(n) AS total")))
                    .thenReturn(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("total", 1L))));
            assertTrue(session.existsById(Player.class, 1L));

            when(mockExecutor.query(
                            eq("sports"),
                            eq("MATCH (n@`Player`{`id`: 99}) RETURN count(n) AS total")))
                    .thenReturn(
                            Collections.singletonList(
                                    NebulaRow.of(Collections.singletonMap("total", 0L))));
            assertFalse(session.existsById(Player.class, 99L));

            // deleteById, detachDeleteById, deleteAll
            when(mockExecutor.update(eq("sports"), anyString())).thenReturn(1);
            assertEquals(1, session.deleteById(Player.class, 1L));
            assertEquals(1, session.detachDeleteById(Player.class, 1L));
            assertEquals(1, session.deleteAll(Player.class, true));

            // Ad-hoc query, queryForObject, execute & direct POJO parameter to session.selectOne
            Map<String, Object> adhocRow = new LinkedHashMap<>();
            adhocRow.put("id", 7L);
            adhocRow.put("name", "Charlie");
            adhocRow.put("age", 28);
            when(mockExecutor.query(
                            eq("sports"),
                            eq("MATCH (v@Player{id: 7}) RETURN v.id AS id, "
                                    + "v.name AS name, v.age AS age")))
                    .thenReturn(Collections.singletonList(NebulaRow.of(adhocRow)));
            Player adhoc =
                    session.queryForObject(
                            "MATCH (v@Player{id: #{id}}) RETURN v.id AS id, "
                                    + "v.name AS name, v.age AS age",
                            Collections.singletonMap("id", 7L),
                            Player.class);
            assertEquals("Charlie", adhoc.getName());

            Player paramBean = new Player();
            paramBean.setId(7L);
            Player fromPojoParam =
                    session.selectOne(PlayerMapper.class.getName() + ".findById", paramBean);
            assertEquals("Charlie", fromPojoParam.getName());

            assertEquals(
                    1,
                    session.execute(
                            "MATCH (v@Player{id: #{id}}) SET v.age = #{age}",
                            mapOf("id", 7L, "age", 29)));
        }
    }

    private static final class RecordingListener implements OgmEventListener {
        private final List<String> events;

        RecordingListener(List<String> events) {
            this.events = events;
        }

        @Override
        public void onPreSave(OgmEvent event) {
            events.add("PRE_SAVE");
            if (event.getEntity() instanceof VersionedDoc) {
                ((VersionedDoc) event.getEntity()).auditNote = "audited";
            }
        }

        @Override
        public void onPostSave(OgmEvent event) {
            events.add("POST_SAVE");
        }

        @Override
        public void onPreDelete(OgmEvent event) {
            events.add("PRE_DELETE");
        }

        @Override
        public void onPostDelete(OgmEvent event) {
            events.add("POST_DELETE");
        }
    }

    private static Map<String, Object> playerRow(long id, String name, int age) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("n0", age);
        row.put("n1", id);
        row.put("n2", name);
        return row;
    }

    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }
}
