package com.vesoft.nebula.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.Property;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.annotation.StartNode;
import com.vesoft.nebula.orm.annotation.Transient;
import com.vesoft.nebula.orm.config.NebulaOrmBuilder;
import com.vesoft.nebula.orm.executor.GqlExecutor;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import com.vesoft.nebula.orm.session.NodeQuery;
import com.vesoft.nebula.orm.session.NodeQuery.Comparison;
import com.vesoft.nebula.orm.session.NodeQuery.Direction;
import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import com.vesoft.nebula.orm.session.RelationshipSaveMode;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GraphEntityTest {
    private final InMemoryGqlExecutor executor = new InMemoryGqlExecutor();

    @Test
    void savesLoadsAndDeletesNodesAlongsideExistingMapper() {
        try (NebulaOgmSession session = builder().build().openSession()) {
            PlayerNode player = new PlayerNode(3L, "O'Neil\\path");
            assertEquals(1, session.save(player));
            String insert = lastQuery();
            assertTrue(insert.startsWith("sports::INSERT OR UPDATE (@`Player`{"));
            assertTrue(insert.contains("`id`: 3"));
            assertTrue(insert.contains("`name`: 'O\\'Neil\\\\path'"));
            assertFalse(insert.contains("ignored"));

            executor.setNextRows(Collections.singletonList(nodeRow("n", 3, player.displayName)));
            PlayerNode loaded = session.load(PlayerNode.class, 3L);
            assertEquals(3L, loaded.id);
            assertEquals(player.displayName, loaded.displayName);
            assertEquals("local", loaded.ignored);
            assertTrue(lastQuery().contains("MATCH (n@`Player`{`id`: 3}) RETURN"));
            assertEquals(1, session.loadAll(PlayerNode.class).size());

            executor.setNextRows(
                    Collections.singletonList(NebulaRow.of(Collections.singletonMap("total", 1L))));
            assertEquals(1L, session.getMapper(CountMapper.class).count());
            assertEquals(1, session.delete(player));
            assertEquals("sports::MATCH (n@`Player`{`id`: 3}) DELETE n", lastQuery());
        }
    }

    @Test
    void savesLoadsAndDeletesDirectedEdgesWithProperties() {
        try (NebulaOgmSession session = builder().build().openSession()) {
            Rated rating = new Rated();
            rating.source = new PlayerNode(3L, "Source");
            rating.target = new PlayerNode(4L, "Target");
            rating.score = 5;
            assertEquals(1, session.save(rating));
            assertEquals("sports::MATCH (s@`Player`{`id`: 3}), (t@`Player`{`id`: 4}) "
                + "INSERT OR UPDATE (s)-[@`Rated`{`score`: 5}]->(t)", lastQuery());

            Map<String, Object> result = new LinkedHashMap<>(nodeRow("s", 3, "Source").getValues());
            result.putAll(nodeRow("t", 4, "Target").getValues());
            result.put("r0", 5L);
            executor.setNextRows(Collections.singletonList(NebulaRow.of(result)));
            Rated loaded = session.loadRelationship(Rated.class, 3L, 4L);
            assertEquals("Source", loaded.source.displayName);
            assertEquals(4L, loaded.target.id);
            assertEquals(5, loaded.score);
            assertTrue(lastQuery().contains(")-[r@`Rated`]->("));

            assertEquals(1, session.delete(loaded));
            assertEquals(
                    "sports::MATCH (s@`Player`{`id`: 3})-[r@`Rated`]->(t@`Player`{`id`: 4}) DELETE "
                        + "r",
                    lastQuery());
        }
    }

    @Test
    void validatesIdentityAndRegistrationAndHandlesMissingOrDuplicateRows() {
        assertThrows(
                IllegalArgumentException.class,
            () ->
                        new NebulaOrmBuilder()
                                .graph("sports")
                                .executor(executor)
                                .addEntity(Rated.class)
                                .build());
        assertThrows(
                IllegalArgumentException.class,
            () -> builder().addEntity(InvalidNode.class).build());
        try (NebulaOgmSession session = builder().build().openSession()) {
            assertThrows(IllegalArgumentException.class, () -> session.load(PlayerNode.class, "3"));
            assertThrows(IllegalArgumentException.class, () -> session.save(new PlayerNode()));
            assertThrows(IllegalArgumentException.class, () -> session.save(new Rated()));
            assertTrue(executor.getHistory().isEmpty());

            assertNull(session.load(PlayerNode.class, 3L));
            assertNull(session.loadRelationship(Rated.class, 3L, 4L));
            assertTrue(session.loadAll(PlayerNode.class).isEmpty());

            NebulaRow row = nodeRow("n", 3, "Player");
            executor.setNextRows(Arrays.asList(row, row));
            assertThrows(IllegalStateException.class, () -> session.load(PlayerNode.class, 3L));

            executor.setNextRows(Collections.singletonList(
                NebulaRow.of(Collections.singletonMap("n0", "incomplete"))));
            assertThrows(IllegalStateException.class, () -> session.load(PlayerNode.class, 3L));
        }
    }

    @Test
    void rejectsNullAndOutOfRangeValuesForPrimitiveRelationshipProperties() {
        try (NebulaOgmSession session = builder().build().openSession()) {
            Map<String, Object> row = new LinkedHashMap<>(nodeRow("s", 3, "Source").getValues());
            row.putAll(nodeRow("t", 4, "Target").getValues());
            for (Number invalid : Arrays.asList(null, 1.5, (long) Integer.MAX_VALUE + 1)) {
                row.put("r0", invalid);
                executor.setNextRows(Collections.singletonList(NebulaRow.of(row)));
                IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> session.loadRelationship(Rated.class, 3L, 4L));
                assertTrue(error.getMessage().endsWith(".score"), error.getMessage());
            }
        }
    }

    @Test
    void failsAtFactoryBuildForDuplicateGraphPropertyNames() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
            () -> builder().addEntity(DuplicateProperties.class).build());
        assertTrue(error.getMessage().contains("Duplicate property"), error.getMessage());
        assertTrue(executor.getHistory().isEmpty());
    }

    @Test
    void rejectsInvalidDepthsAndConflictingInstancesBeforeWriting() {
        try (NebulaOgmSession session =
                builder().addEntity(LinkedNode.class).build().openSession()) {
            LinkedNode root = new LinkedNode(1L);
            assertThrows(IllegalArgumentException.class, () -> session.save(root, -2));
            assertThrows(
                    IllegalArgumentException.class, () -> session.load(LinkedNode.class, 1L, -2));
            assertThrows(
                    IllegalArgumentException.class, () -> session.loadAll(LinkedNode.class, -2));
            assertThrows(
                    IllegalArgumentException.class,
                () -> session.loadRelationship(Rated.class, 3L, 4L, -2));

            root.next = new LinkedNode(1L);
            assertThrows(IllegalArgumentException.class, () -> session.save(root));
            root.next = new LinkedNode(2L);
            root.next.label = String.valueOf((char) 0);
            assertThrows(IllegalArgumentException.class, () -> session.save(root));
            assertTrue(executor.getHistory().isEmpty());
        }
    }

    @Test
    void rejectsMultipleNeighboursForASingleValuedAssociation() {
        GqlExecutor perQuery = mock(GqlExecutor.class);
        when(perQuery.query(eq("sports"), anyString()))
            .thenReturn(Collections.singletonList(nodeRow("n", 1, "Root")))
            .thenReturn(Arrays.asList(nodeRow("a", 2, "First"), nodeRow("a", 3, "Second")));
        try (NebulaOgmSession session = new NebulaOrmBuilder().graph("sports").executor(perQuery)
            .addEntity(LinkedNode.class).build().openSession()) {
            IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> session.load(LinkedNode.class, 1L, 1));
            assertTrue(error.getMessage().contains("single-valued field"));
        }
    }

    @Test
    void retriesAFailedEdgeDeletionAndForgetsItAfterSuccess() {
        GqlExecutor driver = mock(GqlExecutor.class);
        when(driver.query(eq("sports"), anyString()))
            .thenReturn(Collections.singletonList(nodeRow("n", 1, "Root")))
            .thenReturn(Collections.singletonList(nodeRow("a", 2, "Child")));
        when(driver.update(eq("sports"), endsWith("DELETE r")))
            .thenThrow(new IllegalStateException("Temporary write failure")).thenReturn(1);
        try (NebulaOgmSession session = new NebulaOrmBuilder().graph("sports").executor(driver)
            .addEntity(LinkedNode.class).build().openSession()) {
            LinkedNode root = session.load(LinkedNode.class, 1L, 1);
            assertNotNull(root.next);
            root.next = null;
            assertThrows(IllegalStateException.class,
                () -> session.save(root, RelationshipSaveMode.DELETE_REMOVED));
            assertEquals(1, session.save(root, RelationshipSaveMode.DELETE_REMOVED));
            assertEquals(0, session.save(root, RelationshipSaveMode.DELETE_REMOVED));
            verify(driver, times(2)).update("sports",
                "MATCH (s@`LinkedNode`{`id`: 1})-[r@`Next`]->(t@`LinkedNode`{`id`: 2}) DELETE r");
        }
    }

    @Test
    void preservesEdgesThatCouldNotBeRepresentedInASet() {
        GqlExecutor driver = mock(GqlExecutor.class);
        when(driver.query(eq("sports"), anyString()))
                .thenReturn(Collections.singletonList(nodeRow("n", 1, "Root")))
                .thenReturn(
                        Arrays.asList(
                                nodeRow("a", 2, "Same label"), nodeRow("a", 3, "Same label")));
        try (NebulaOgmSession session = new NebulaOrmBuilder().graph("sports").executor(driver)
            .addEntity(SetNode.class).build().openSession()) {
            SetNode root = session.load(SetNode.class, 1L, 1);
            assertEquals(1, root.next.size());
            assertEquals(2L, root.next.iterator().next().id);
            session.save(root, 1, RelationshipSaveMode.DELETE_REMOVED);
            root.next.clear();
            session.save(root, 1, RelationshipSaveMode.DELETE_REMOVED);
            verify(driver).update(eq("sports"), endsWith("DELETE r"));
            verify(driver)
                    .update(
                            "sports",
                            "MATCH (s@`SetNode`{`id`: 1})-[r@`Next`]->(t@`SetNode`{`id`: 2}) "
                                + "DELETE r");
        }
    }

    @Test
    void rejectsUnmappedQueryPropertiesAndInvalidPageBoundaries() {
        assertThrows(IllegalArgumentException.class, () -> NodeQuery.builder().page(-1, 3));
        assertThrows(IllegalArgumentException.class, () -> NodeQuery.builder().page(0, 0));
        assertThrows(IllegalArgumentException.class,
            () -> NodeQuery.builder().page(Long.MAX_VALUE, 2));
        try (NebulaOgmSession session = builder().build().openSession()) {
            assertThrows(IllegalArgumentException.class, () -> session.loadAll(PlayerNode.class,
                NodeQuery.builder().where(Filter.in("unknown", Collections.emptyList())).build(),
                0));
            assertThrows(IllegalArgumentException.class, () -> session.loadAll(PlayerNode.class,
                NodeQuery.builder().orderBy("name DESC", Direction.ASC).build(), 0));
            assertThrows(IllegalArgumentException.class, () -> session.loadAll(PlayerNode.class,
                NodeQuery.builder().orderBy("displayName", Direction.ASC)
                    .orderBy("name", Direction.DESC).build(), 0));
            assertTrue(executor.getHistory().isEmpty());
        }
    }

    @Test
    void rendersEscapedValuesAndStablePagesFromAnImmutableQuery() {
        try (NebulaOgmSession session = builder().build().openSession()) {
            NodeQuery.Builder query = NodeQuery.builder()
                .where(Filter.compare("displayName", Comparison.EQ, "O'Neil\\path"))
                .orderBy("name", Direction.DESC);
            NodeQuery first = query.page(0, 2).build();
            NodeQuery second = query.page(1, 2).build();
            session.loadAll(PlayerNode.class, first, 0);
            assertEquals("sports::MATCH (n@`Player`) WHERE n.`name` = 'O\\'Neil\\\\path' "
                + "RETURN n.`id` AS n0, n.`name` AS n1 ORDER BY n1 DESC, n0 ASC OFFSET 0 LIMIT 2",
                lastQuery());
            session.loadAll(PlayerNode.class, second, 0);
            assertTrue(lastQuery().endsWith("ORDER BY n1 DESC, n0 ASC OFFSET 2 LIMIT 2"));
        }
    }

    private NebulaOrmBuilder builder() {
        return new NebulaOrmBuilder().graph("sports").executor(executor)
            .addEntity(Rated.class).addEntity(PlayerNode.class).addMapper(CountMapper.class);
    }

    private String lastQuery() {
        return executor.getHistory().get(executor.getHistory().size() - 1);
    }

    private static NebulaRow nodeRow(String prefix, int id, String name) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(prefix + "0", id);
        values.put(prefix + "1", name);
        return NebulaRow.of(values);
    }

    @Mapper
    interface CountMapper {
        @Select("MATCH (n@Player) RETURN count(n) AS total")
        long count();
    }

    static class PlayerIdentity {
        @Id
        Long id;
    }

    @NodeEntity("Player")
    static class PlayerNode extends PlayerIdentity {
        @Property("name")
        private String displayName;

        @Transient
        private String ignored = "local";

        private PlayerNode() {
        }

        PlayerNode(Long id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }
    }

    @RelationshipEntity
    static class Rated {
        @StartNode
        private PlayerNode source;
        @EndNode
        private PlayerNode target;
        private int score;
    }

    @NodeEntity
    static class InvalidNode {
        String property;
    }

    @NodeEntity
    static class DuplicateProperties extends PlayerIdentity {
        @Property("name")
        String displayName;
        String name;
    }

    @NodeEntity
    static class LinkedNode {
        @Id
        private Long id;
        private String label;
        @Relationship(type = "Next")
        private LinkedNode next;

        private LinkedNode() {
        }

        private LinkedNode(long id) {
            this.id = id;
        }
    }

    @NodeEntity
    static class SetNode {
        @Id
        private Long id;
        private String label;
        @Relationship(type = "Next")
        private Set<SetNode> next;

        @Override
        public boolean equals(Object other) {
            return other instanceof SetNode && Objects.equals(label, ((SetNode) other).label);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(label);
        }
    }
}
