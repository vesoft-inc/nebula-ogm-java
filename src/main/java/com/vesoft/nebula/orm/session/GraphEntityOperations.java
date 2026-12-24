package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.binding.GqlTemplateEngine;
import com.vesoft.nebula.orm.config.NebulaOrmConfiguration;
import com.vesoft.nebula.orm.event.OgmEvent;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;

final class GraphEntityOperations {
    interface SessionGateway {
        List<NebulaRow> query(String gql);

        int update(String gql);
    }

    private final NebulaOrmConfiguration configuration;
    private final Map<Class<?>, GraphEntityMapping> mappings;

    GraphEntityOperations(NebulaOrmConfiguration configuration, Collection<Class<?>> entityTypes) {
        this.configuration = configuration;
        Map<Class<?>, GraphEntityMapping> registered = new LinkedHashMap<>();
        for (Class<?> type : entityTypes) {
            Objects.requireNonNull(type, "entity type");
            registered.computeIfAbsent(
                    type,
                t ->
                        new GraphEntityMapping(
                                t,
                                configuration.getTypeHandlers(),
                                configuration.getIdStrategies()));
        }
        mappings = Collections.unmodifiableMap(registered);
        for (GraphEntityMapping mapping : mappings.values()) {
            if (mapping.relationship) {
                mapping(mapping.startType(), false);
                mapping(mapping.endType(), false);
            }
        }
        for (GraphEntityMapping mapping : mappings.values()) {
            for (GraphAssociation association : mapping.associations) {
                association.bind(mapping, mappings);
            }
        }
    }

    Collection<GraphEntityMapping> allMappings() {
        return mappings.values();
    }

    int save(
            Object entity,
            RelationshipSaveMode mode,
            AssociationSnapshots snapshots,
            SessionGateway gateway,
            List<OgmEventListener> listeners) {
        GraphEntityMapping mapping = mappingFor(entity);
        return save(entity, mapping, mapping.relationship ? 0 : -1, mode, snapshots, gateway,
                listeners);
    }

    int save(
            Object entity,
            int depth,
            RelationshipSaveMode mode,
            AssociationSnapshots snapshots,
            SessionGateway gateway,
            List<OgmEventListener> listeners) {
        validateDepth(depth);
        return save(entity, mappingFor(entity), depth, mode, snapshots, gateway, listeners);
    }

    private int save(
            Object entity,
            GraphEntityMapping mapping,
            int depth,
            RelationshipSaveMode mode,
            AssociationSnapshots snapshots,
            SessionGateway gateway,
            List<OgmEventListener> listeners) {
        Objects.requireNonNull(mode, "relationship save mode");
        return new GraphTraversal(this, snapshots, gateway, listeners)
                .save(mapping, entity, depth, mode);
    }

    int saveAll(
            Iterable<?> entities,
            Integer depth,
            RelationshipSaveMode mode,
            AssociationSnapshots snapshots,
            SessionGateway gateway,
            List<OgmEventListener> listeners) {
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(mode, "relationship save mode");
        if (depth != null) {
            validateDepth(depth);
        }
        int total = 0;
        for (Object entity : entities) {
            int count =
                    depth == null
                            ? save(entity, mode, snapshots, gateway, listeners)
                            : save(entity, depth, mode, snapshots, gateway, listeners);
            total = Math.addExact(total, count);
        }
        return total;
    }

    String renderNodeSave(GraphEntityMapping mapping, Object entity) {
        Map<String, Object> values = new LinkedHashMap<>();
        return render(
                "INSERT OR UPDATE (@"
                        + mapping.name
                        + mapping.writeProperties(entity, values)
                        + ")",
                values);
    }

    String renderVersionedNodeInsert(
            GraphEntityMapping mapping, Object entity, long initialVersion) {
        Map<String, Object> values = new LinkedHashMap<>();
        return render(
                "INSERT (@"
                        + mapping.name
                        + mapping.writePropertiesWithOverride(
                                entity, values, mapping.versionProperty(), initialVersion)
                        + ")",
                values);
    }

    String renderVersionedNodeUpdate(
            GraphEntityMapping mapping,
            Object entity,
            Object id,
            long expectedVersion,
            long nextVersion) {
        Map<String, Object> values = new LinkedHashMap<>();
        String pattern = mapping.nodePattern("n", "id", id, values);
        values.put("expectedVersion", expectedVersion);
        String assignments =
                mapping.writeSetAssignments(
                        "n", entity, values, mapping.versionProperty(), nextVersion);
        return render(
                "MATCH "
                        + pattern
                        + " WHERE n."
                        + mapping.versionProperty()
                        + " = #{expectedVersion} SET "
                        + assignments,
                values);
    }

    String renderEdgeSave(GraphTraversal.EdgeKey key, Object entity) {
        Map<String, Object> values = new LinkedHashMap<>();
        String source = key.start.mapping.nodePattern("s", "start", key.start.id, values);
        String target = key.end.mapping.nodePattern("t", "end", key.end.id, values);
        String properties =
                entity == null ? "" : mappingFor(entity).writeProperties(entity, values);
        return render(
                "MATCH "
                        + source
                        + ", "
                        + target
                        + " INSERT OR UPDATE (s)-[@"
                        + key.name
                        + properties
                        + "]->(t)",
                values);
    }

    String renderEdgeDelete(GraphTraversal.EdgeKey key) {
        Map<String, Object> values = new LinkedHashMap<>();
        String pattern =
                relationshipPattern(
                        key.name,
                        key.start.mapping,
                        key.end.mapping,
                        key.start.id,
                        key.end.id,
                        values);
        return render("MATCH " + pattern + " DELETE r", values);
    }

    <T> T load(
            Class<T> type,
            Object id,
            int depth,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        validateDepth(depth);
        GraphEntityMapping mapping = mapping(type, false);
        Map<String, Object> values = new LinkedHashMap<>();
        String pattern = mapping.nodePattern("n", "id", id, values);
        NebulaRow row =
                unique(
                        query(
                                gateway,
                                "MATCH " + pattern + " RETURN " + projectNode(mapping) + " LIMIT 2",
                                values),
                        type);
        if (row == null) {
            return null;
        }
        T entity = type.cast(mapping.hydrate("n", row));
        expand(mapping, Collections.singletonList(entity), depth, snapshots, gateway);
        return entity;
    }

    <T> List<T> loadAll(
            Class<T> type,
            NodeQuery nodeQuery,
            int depth,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        validateDepth(depth);
        GraphEntityMapping mapping = mapping(type, false);
        Map<String, Object> values = new LinkedHashMap<>();
        String gql =
                new NodeQueryRenderer(mapping, values)
                        .render(Objects.requireNonNull(nodeQuery, "query"));
        List<NebulaRow> rows = query(gateway, gql, values);
        List<T> entities = new ArrayList<>(rows.size());
        for (NebulaRow row : rows) {
            entities.add(type.cast(mapping.hydrate("n", row)));
        }
        expand(mapping, entities, depth, snapshots, gateway);
        return entities;
    }

    <T> List<T> loadAllByIds(
            Class<T> type,
            Collection<?> ids,
            int depth,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        validateDepth(depth);
        Objects.requireNonNull(ids, "ids");
        GraphEntityMapping mapping = mapping(type, false);
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }
        List<Object> validated = new ArrayList<>(ids.size());
        for (Object id : ids) {
            validated.add(mapping.validateId(id));
        }
        NodeQuery query =
                NodeQuery.builder()
                        .where(NodeQuery.Filter.in(stripBackticks(mapping.idProperty()), validated))
                        .build();
        return loadAll(type, query, depth, snapshots, gateway);
    }

    <T> Page<T> loadPage(
            Class<T> type,
            NodeQuery query,
            int depth,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        Objects.requireNonNull(query, "query");
        if (query.pageSize < 1) {
            throw new IllegalArgumentException(
                    "loadPage requires a NodeQuery configured with page(index, size)");
        }
        List<T> content = loadAll(type, query, depth, snapshots, gateway);
        long total = count(type, query, gateway);
        return new Page<>(content, query.pageIndex, query.pageSize, total);
    }

    long count(Class<?> type, NodeQuery query, SessionGateway gateway) {
        GraphEntityMapping mapping = mapping(type, false);
        Map<String, Object> values = new LinkedHashMap<>();
        String gql = new NodeQueryRenderer(mapping, values).renderCount(query);
        List<NebulaRow> rows = query(gateway, gql, values);
        if (rows.isEmpty()) {
            return 0L;
        }
        Object raw = rows.get(0).getValues().values().iterator().next();
        return raw == null ? 0L : ((Number) raw).longValue();
    }

    boolean existsById(Class<?> type, Object id, SessionGateway gateway) {
        GraphEntityMapping mapping = mapping(type, false);
        Map<String, Object> values = new LinkedHashMap<>();
        String pattern = mapping.nodePattern("n", "id", id, values);
        List<NebulaRow> rows =
                query(gateway, "MATCH " + pattern + " RETURN count(n) AS total", values);
        if (rows.isEmpty()) {
            return false;
        }
        Object raw = rows.get(0).getValues().values().iterator().next();
        return raw != null && ((Number) raw).longValue() > 0L;
    }

    <T> T loadRelationship(
            Class<T> type,
            Object startId,
            Object endId,
            int depth,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        validateDepth(depth);
        GraphEntityMapping edge = mapping(type, true);
        GraphEntityMapping start = mapping(edge.startType(), false);
        GraphEntityMapping end = mapping(edge.endType(), false);
        Map<String, Object> values = new LinkedHashMap<>();
        final String pattern = relationshipPattern(edge.name, start, end, startId, endId, values);
        StringJoiner columns = new StringJoiner(", ");
        start.project("s", columns);
        edge.project("r", columns);
        end.project("t", columns);
        NebulaRow row =
                unique(
                        query(
                                gateway,
                                "MATCH " + pattern + " RETURN " + columns + " LIMIT 2",
                                values),
                        type);
        if (row == null) {
            return null;
        }
        Object entity = edge.hydrate("r", row);
        edge.setEndpoints(entity, start.hydrate("s", row), end.hydrate("t", row));
        new GraphTraversal(this, snapshots, gateway, Collections.emptyList())
                .expandEdge(edge, entity, depth);
        return type.cast(entity);
    }

    int delete(
            Object entity,
            boolean detach,
            AssociationSnapshots snapshots,
            SessionGateway gateway,
            List<OgmEventListener> listeners) {
        GraphEntityMapping mapping = mappingFor(entity);
        fireDeleteEvent(OgmEvent.Type.PRE_DELETE, entity, listeners);
        Map<String, Object> values = new LinkedHashMap<>();
        if (!mapping.relationship) {
            Object id = mapping.idOf(entity);
            String pattern = mapping.nodePattern("n", "id", id, values);
            int count =
                    gateway.update(
                            render(
                                    "MATCH "
                                            + pattern
                                            + (detach ? " DETACH DELETE n" : " DELETE n"),
                                    values));
            snapshots.forgetNode(new GraphTraversal.NodeKey(mapping, id, true));
            fireDeleteEvent(OgmEvent.Type.POST_DELETE, entity, listeners);
            return count;
        }
        if (detach) {
            throw new IllegalArgumentException("detachDelete is only supported for node entities");
        }
        GraphEntityMapping start = mapping(mapping.startType(), false);
        GraphEntityMapping end = mapping(mapping.endType(), false);
        Object startId = start.idOf(mapping.startNode(entity));
        Object endId = end.idOf(mapping.endNode(entity));
        String pattern = relationshipPattern(mapping.name, start, end, startId, endId, values);
        int count = gateway.update(render("MATCH " + pattern + " DELETE r", values));
        snapshots.forget(
                new GraphTraversal.EdgeKey(
                        mapping.name,
                        new GraphTraversal.NodeKey(start, startId, true),
                        new GraphTraversal.NodeKey(end, endId, true)));
        fireDeleteEvent(OgmEvent.Type.POST_DELETE, entity, listeners);
        return count;
    }

    int deleteById(
            Class<?> type,
            Object id,
            boolean detach,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        GraphEntityMapping mapping = mapping(type, false);
        Map<String, Object> values = new LinkedHashMap<>();
        String pattern = mapping.nodePattern("n", "id", id, values);
        int count =
                gateway.update(
                        render(
                                "MATCH " + pattern + (detach ? " DETACH DELETE n" : " DELETE n"),
                                values));
        snapshots.forgetNode(new GraphTraversal.NodeKey(mapping, id, true));
        return count;
    }

    int deleteAll(
            Class<?> type,
            NodeQuery query,
            boolean detach,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        GraphEntityMapping mapping = mapping(type, false);
        Map<String, Object> values = new LinkedHashMap<>();
        String gql = new NodeQueryRenderer(mapping, values).renderDelete(query, detach);
        int count = gateway.update(render(gql, values));
        snapshots.clear();
        return count;
    }

    private void expand(
            GraphEntityMapping mapping,
            List<?> roots,
            int depth,
            AssociationSnapshots snapshots,
            SessionGateway gateway) {
        if (roots.isEmpty()) {
            return;
        }
        if (depth != 0 && !mapping.associations.isEmpty()) {
            new GraphTraversal(this, snapshots, gateway, Collections.emptyList())
                    .expand(mapping, roots, depth);
        } else {
            for (Object root : roots) {
                mapping.invokePostLoad(root);
            }
        }
    }

    private static void fireDeleteEvent(
            OgmEvent.Type type, Object entity, List<OgmEventListener> listeners) {
        if (listeners == null || listeners.isEmpty()) {
            return;
        }
        OgmEvent event = new OgmEvent(type, entity);
        for (OgmEventListener listener : listeners) {
            if (type == OgmEvent.Type.PRE_DELETE) {
                listener.onPreDelete(event);
            } else {
                listener.onPostDelete(event);
            }
        }
    }

    private static String stripBackticks(String identifier) {
        return identifier.length() >= 2
                        && identifier.startsWith("`")
                        && identifier.endsWith("`")
                ? identifier.substring(1, identifier.length() - 1)
                : identifier;
    }

    private static void validateDepth(int depth) {
        if (depth < -1) {
            throw new IllegalArgumentException("Depth must be -1 or nonnegative");
        }
    }

    private static String relationshipPattern(
            String edgeName,
            GraphEntityMapping start,
            GraphEntityMapping end,
            Object startId,
            Object endId,
            Map<String, Object> values) {
        return start.nodePattern("s", "start", startId, values)
                + "-[r@"
                + edgeName
                + "]->"
                + end.nodePattern("t", "end", endId, values);
    }

    private static String projectNode(GraphEntityMapping mapping) {
        StringJoiner columns = new StringJoiner(", ");
        mapping.project("n", columns);
        return columns.toString();
    }

    private GraphEntityMapping mappingFor(Object entity) {
        return mapping(Objects.requireNonNull(entity, "entity").getClass());
    }

    private GraphEntityMapping mapping(Class<?> type, boolean relationship) {
        GraphEntityMapping mapping = mapping(type);
        if (mapping.relationship != relationship) {
            throw new IllegalArgumentException(
                    "Expected a "
                            + (relationship ? "relationship" : "node")
                            + " entity: "
                            + type.getName());
        }
        return mapping;
    }

    GraphEntityMapping mapping(Class<?> type) {
        GraphEntityMapping mapping = mappings.get(Objects.requireNonNull(type, "entity type"));
        if (mapping == null) {
            throw new IllegalArgumentException("Unregistered entity type: " + type.getName());
        }
        return mapping;
    }

    private static NebulaRow unique(List<NebulaRow> rows, Class<?> type) {
        if (rows.size() > 1) {
            throw new IllegalStateException(
                    "Multiple results for the identity of " + type.getName());
        }
        return rows.isEmpty() ? null : rows.get(0);
    }

    List<NebulaRow> query(SessionGateway gateway, String template, Map<String, Object> values) {
        return gateway.query(render(template, values));
    }

    private String render(String template, Map<String, Object> values) {
        return GqlTemplateEngine.render(template, values, configuration.getTypeHandlers());
    }
}
