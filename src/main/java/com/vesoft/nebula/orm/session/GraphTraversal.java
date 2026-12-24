package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.event.OgmEvent;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.exception.OptimisticLockingException;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.session.AssociationSnapshots.Snapshot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;

/** Traversal and identity tracking scoped to one save or load. */
final class GraphTraversal {
    private final GraphEntityOperations operations;
    private final AssociationSnapshots snapshots;
    private final GraphEntityOperations.SessionGateway gateway;
    private final List<OgmEventListener> listeners;

    GraphTraversal(
            GraphEntityOperations operations,
            AssociationSnapshots snapshots,
            GraphEntityOperations.SessionGateway gateway,
            List<OgmEventListener> listeners) {
        this.operations = operations;
        this.snapshots = snapshots;
        this.gateway = gateway;
        this.listeners = listeners == null ? Collections.emptyList() : listeners;
    }

    int save(GraphEntityMapping mapping, Object entity, int depth, RelationshipSaveMode mode) {
        SavePlan plan = new SavePlan(mode);
        if (mapping.relationship) {
            plan.prepareRelationshipEndpoints(mapping, entity, depth != 0);
            EdgeKey key = edgeKey(mapping, entity);
            plan.addEdge(key, entity);
            if (depth != 0) {
                plan.addNode(key.start, mapping.startNode(entity), nextDepth(depth));
                plan.addNode(key.end, mapping.endNode(entity), nextDepth(depth));
            }
        } else {
            plan.prepareEntity(mapping, entity);
            plan.addNode(new NodeKey(mapping, entity), entity, depth);
        }
        while (!plan.pending.isEmpty()) {
            Visit visit = plan.pending.remove();
            for (GraphAssociation association : visit.key.mapping.associations) {
                plan.collectAssociation(visit, association);
            }
        }
        return plan.execute();
    }

    void expand(GraphEntityMapping mapping, List<?> roots, int depth) {
        LoadPlan plan = new LoadPlan();
        for (Object root : roots) {
            plan.addNode(new NodeKey(mapping, root), root, depth);
        }
        plan.expand();
        plan.notifyPostLoad();
    }

    void expandEdge(GraphEntityMapping mapping, Object entity, int depth) {
        LoadPlan plan = new LoadPlan();
        EdgeKey key = edgeKey(mapping, entity);
        Object source = plan.addNode(key.start, mapping.startNode(entity), depth);
        Object target = plan.addNode(key.end, mapping.endNode(entity), depth);
        mapping.setEndpoints(entity, source, target);
        plan.edges.computeIfAbsent(mapping, ignored -> new HashMap<>()).put(key, entity);
        plan.hydrated.add(new Hydrated(mapping, entity));
        plan.expand();
        plan.notifyPostLoad();
    }

    private EdgeKey edgeKey(GraphEntityMapping edge, Object entity) {
        return new EdgeKey(
                edge.name,
                new NodeKey(operations.mapping(edge.startType()), edge.startNode(entity)),
                new NodeKey(operations.mapping(edge.endType()), edge.endNode(entity)));
    }

    private static int nextDepth(int depth) {
        return depth < 0 ? -1 : depth - 1;
    }

    private static EdgeKey directed(GraphAssociation association, NodeKey owner, NodeKey target) {
        return association.outgoing
                ? new EdgeKey(association.name, owner, target)
                : new EdgeKey(association.name, target, owner);
    }

    private void firePreSave(Object entity) {
        if (listeners.isEmpty() || entity == null) {
            return;
        }
        OgmEvent event = new OgmEvent(OgmEvent.Type.PRE_SAVE, entity);
        for (OgmEventListener listener : listeners) {
            listener.onPreSave(event);
        }
    }

    private void firePostSave(Object entity) {
        if (listeners.isEmpty() || entity == null) {
            return;
        }
        OgmEvent event = new OgmEvent(OgmEvent.Type.POST_SAVE, entity);
        for (OgmEventListener listener : listeners) {
            listener.onPostSave(event);
        }
    }

    private static final class Hydrated {
        final GraphEntityMapping mapping;
        final Object entity;

        Hydrated(GraphEntityMapping mapping, Object entity) {
            this.mapping = mapping;
            this.entity = entity;
        }
    }

    private static final class NodeWrite {
        final NodeKey key;
        final Object entity;
        final String statement;
        final boolean optimisticLocked;
        final Number expectedVersion;
        final Long nextVersion;

        NodeWrite(
                NodeKey key,
                Object entity,
                String statement,
                boolean optimisticLocked,
                Number expectedVersion,
                Long nextVersion) {
            this.key = key;
            this.entity = entity;
            this.statement = statement;
            this.optimisticLocked = optimisticLocked;
            this.expectedVersion = expectedVersion;
            this.nextVersion = nextVersion;
        }
    }

    private final class SavePlan {
        private final Map<NodeKey, Object> nodes = new LinkedHashMap<>();
        private final Map<EdgeKey, Object> edges = new LinkedHashMap<>();
        private final Deque<Visit> pending = new ArrayDeque<>();
        private final Map<EdgeKey, Set<Snapshot>> writtenAssociations = new HashMap<>();
        private final Set<EdgeKey> removed = new LinkedHashSet<>();
        private final Set<Object> prepared =
                Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        private final RelationshipSaveMode mode;

        SavePlan(RelationshipSaveMode mode) {
            this.mode = mode;
        }

        void prepareEntity(GraphEntityMapping mapping, Object entity) {
            if (entity != null && prepared.add(entity)) {
                firePreSave(entity);
                mapping.ensureId(entity);
            }
        }

        void prepareRelationshipEndpoints(
                GraphEntityMapping edgeMapping, Object edgeEntity, boolean includeEndpoints) {
            prepareEntity(edgeMapping, edgeEntity);
            if (includeEndpoints) {
                Object startNode = edgeMapping.startNode(edgeEntity);
                Object endNode = edgeMapping.endNode(edgeEntity);
                if (startNode != null) {
                    prepareEntity(operations.mapping(edgeMapping.startType()), startNode);
                }
                if (endNode != null) {
                    prepareEntity(operations.mapping(edgeMapping.endType()), endNode);
                }
            }
        }

        void addNode(NodeKey key, Object entity, int depth) {
            Object previous = nodes.putIfAbsent(key, entity);
            if (previous == null && depth != 0) {
                pending.add(new Visit(key, entity, depth));
            } else if (previous != null && previous != entity) {
                throw new IllegalArgumentException("Distinct objects share node identity " + key);
            }
        }

        void addEdge(EdgeKey key, Object entity) {
            Object previous = edges.putIfAbsent(key, entity);
            if (previous != null && entity != null && previous != entity) {
                throw new IllegalArgumentException(
                        "Distinct objects share relationship identity "
                                + key.name
                                + " between "
                                + key.start
                                + " and "
                                + key.end);
            }
        }

        void collectAssociation(Visit owner, GraphAssociation association) {
            Snapshot snapshot = snapshots.find(owner.entity, owner.key, association);
            Set<EdgeKey> current = new HashSet<>();
            for (Object value : association.values(owner.entity)) {
                EdgeKey edge = addAssociation(owner, association, value);
                if (snapshot != null && current.add(edge)) {
                    writtenAssociations
                            .computeIfAbsent(edge, ignored -> new HashSet<>())
                            .add(snapshot);
                }
            }
            if (snapshot != null && mode == RelationshipSaveMode.DELETE_REMOVED) {
                for (EdgeKey edge : snapshot.edges) {
                    if (!current.contains(edge)) {
                        removed.add(edge);
                    }
                }
            }
        }

        EdgeKey addAssociation(Visit owner, GraphAssociation association, Object value) {
            GraphEntityMapping expected =
                    association.edge == null ? association.target : association.edge;
            if (value == null || value.getClass() != expected.type) {
                throw association.invalid("Expected an entity of type " + expected.type.getName());
            }
            int depth = nextDepth(owner.depth);
            if (association.edge == null) {
                prepareEntity(association.target, value);
                NodeKey target = new NodeKey(association.target, value);
                addNode(target, value, depth);
                EdgeKey edge = directed(association, owner.key, target);
                addEdge(edge, null);
                return edge;
            }
            GraphEntityMapping edge = association.edge;
            prepareRelationshipEndpoints(edge, value, true);
            EdgeKey key = edgeKey(edge, value);
            Object owningEndpoint =
                    association.outgoing ? edge.startNode(value) : edge.endNode(value);
            if (owningEndpoint != owner.entity) {
                throw association.invalid(
                        "The relationship entity must reference the owning node instance");
            }
            addNode(key.start, edge.startNode(value), depth);
            addNode(key.end, edge.endNode(value), depth);
            addEdge(key, value);
            return key;
        }

        int execute() {
            List<NodeWrite> nodeWrites = new ArrayList<>(nodes.size());
            nodes.forEach((key, entity) -> nodeWrites.add(buildNodeWrite(key, entity)));
            Map<EdgeKey, String> edgeWrites = new LinkedHashMap<>();
            // A loaded inverse field can still contain an edge explicitly removed from the other
            // end.
            edges.forEach(
                (key, entity) -> {
                    if (!removed.contains(key)) {
                        edgeWrites.put(key, operations.renderEdgeSave(key, entity));
                    }
                });
            Map<EdgeKey, String> edgeDeletes = new LinkedHashMap<>();
            removed.forEach(key -> edgeDeletes.put(key, operations.renderEdgeDelete(key)));

            int affected = 0;
            for (NodeWrite write : nodeWrites) {
                int count = gateway.update(write.statement);
                if (write.optimisticLocked && count == 0) {
                    throw new OptimisticLockingException(
                            write.key.mapping.type, write.key.id, write.expectedVersion);
                }
                if (write.nextVersion != null) {
                    write.key.mapping.writeVersion(write.entity, write.nextVersion);
                }
                affected = Math.addExact(affected, count);
            }
            for (Map.Entry<EdgeKey, String> entry : edgeWrites.entrySet()) {
                int count = gateway.update(entry.getValue());
                Set<Snapshot> fields = writtenAssociations.get(entry.getKey());
                if (fields != null) {
                    fields.forEach(snapshot -> snapshots.record(snapshot, entry.getKey()));
                }
                affected = Math.addExact(affected, count);
            }
            for (Map.Entry<EdgeKey, String> entry : edgeDeletes.entrySet()) {
                int count = gateway.update(entry.getValue());
                for (Snapshot snapshot : snapshots.forget(entry.getKey())) {
                    removeFromLoadedField(snapshot, entry.getKey());
                }
                affected = Math.addExact(affected, count);
            }
            for (Object node : nodes.values()) {
                firePostSave(node);
            }
            for (Map.Entry<EdgeKey, Object> entry : edges.entrySet()) {
                if (entry.getValue() != null && !removed.contains(entry.getKey())) {
                    firePostSave(entry.getValue());
                }
            }
            return affected;
        }

        private NodeWrite buildNodeWrite(NodeKey key, Object entity) {
            GraphEntityMapping mapping = key.mapping;
            if (!mapping.hasVersion()) {
                return new NodeWrite(
                        key,
                        entity,
                        operations.renderNodeSave(mapping, entity),
                        false,
                        null,
                        null);
            }
            Number current = mapping.readVersion(entity);
            if (current == null) {
                return new NodeWrite(
                        key,
                        entity,
                        operations.renderVersionedNodeInsert(mapping, entity, 0L),
                        false,
                        null,
                        0L);
            }
            long expected = current.longValue();
            long next = expected + 1L;
            return new NodeWrite(
                    key,
                    entity,
                    operations.renderVersionedNodeUpdate(mapping, entity, key.id, expected, next),
                    true,
                    current,
                    next);
        }
    }

    private void removeFromLoadedField(Snapshot snapshot, EdgeKey removed) {
        if (!snapshot.owner.hasIdentity(snapshot.entity)) {
            return;
        }
        GraphAssociation association = snapshot.association;
        List<Object> values = new ArrayList<>(association.values(snapshot.entity));
        if (values.removeIf(value -> refersTo(association, value, removed))) {
            association.assign(snapshot.entity, values);
        }
    }

    private static boolean refersTo(GraphAssociation association, Object value, EdgeKey edge) {
        NodeKey other = association.outgoing ? edge.end : edge.start;
        if (association.edge == null) {
            return other.hasIdentity(value);
        }
        GraphEntityMapping mapping = association.edge;
        return value != null
                && value.getClass() == mapping.type
                && edge.start.hasIdentity(mapping.startNode(value))
                && edge.end.hasIdentity(mapping.endNode(value));
    }

    private final class LoadPlan {
        private final Map<NodeKey, Object> nodes = new HashMap<>();
        private final Map<GraphEntityMapping, Map<EdgeKey, Object>> edges = new HashMap<>();
        private final Deque<Visit> pending = new ArrayDeque<>();
        private final Map<Snapshot, Set<EdgeKey>> loaded = new LinkedHashMap<>();
        private final List<Hydrated> hydrated = new ArrayList<>();

        Object addNode(NodeKey key, Object entity, int depth) {
            Object previous = nodes.putIfAbsent(key, entity);
            if (previous != null) {
                return previous;
            }
            hydrated.add(new Hydrated(key.mapping, entity));
            if (depth != 0) {
                pending.add(new Visit(key, entity, depth));
            }
            return entity;
        }

        void expand() {
            while (!pending.isEmpty()) {
                Visit visit = pending.remove();
                for (GraphAssociation association : visit.key.mapping.associations) {
                    loadAssociated(visit, association);
                }
            }
            loaded.forEach(snapshots::register);
        }

        void notifyPostLoad() {
            for (Hydrated item : hydrated) {
                item.mapping.invokePostLoad(item.entity);
            }
        }

        void loadAssociated(Visit owner, GraphAssociation association) {
            Map<String, Object> values = new LinkedHashMap<>();
            String root = owner.key.mapping.nodePattern("n", "id", owner.key.id, values);
            String edge = "[r@" + association.name + "]";
            String link = association.outgoing ? "-" + edge + "->" : "<-" + edge + "-";
            StringJoiner columns = new StringJoiner(", ");
            association.target.project("a", columns);
            if (association.edge != null) {
                association.edge.project("r", columns);
            }
            List<NebulaRow> rows =
                    operations.query(
                            gateway,
                            "MATCH "
                                    + root
                                    + link
                                    + "(a@"
                                    + association.target.name
                                    + ") RETURN "
                                    + columns,
                            values);

            Map<EdgeKey, Object> result = new LinkedHashMap<>();
            for (NebulaRow row : rows) {
                Object candidate = association.target.hydrate("a", row);
                NodeKey target = new NodeKey(association.target, candidate);
                EdgeKey key = directed(association, owner.key, target);
                if (result.containsKey(key)) {
                    throw new IllegalStateException(
                            "Multiple relationships of type "
                                    + association.name
                                    + " between "
                                    + owner.key
                                    + " and "
                                    + target);
                }
                Object node = addNode(target, candidate, nextDepth(owner.depth));
                result.put(
                        key,
                        association.edge == null ? node : loadEdge(association.edge, key, row));
            }
            association.assign(owner.entity, new ArrayList<>(result.values()));
            Collection<?> assigned = association.values(owner.entity);
            if (assigned.size() < result.size()) {
                // A Set can collapse distinct graph entities when their Java equality considers
                // them equal.
                Set<Object> retained = Collections.newSetFromMap(new IdentityHashMap<>());
                retained.addAll(assigned);
                result.values().removeIf(value -> !retained.contains(value));
            }
            loaded.put(new Snapshot(owner.key, owner.entity, association), result.keySet());
        }

        private Object loadEdge(GraphEntityMapping edge, EdgeKey key, NebulaRow row) {
            return edges.computeIfAbsent(edge, ignored -> new HashMap<>())
                    .computeIfAbsent(
                            key,
                        ignored -> {
                            Object entity = edge.hydrate("r", row);
                            edge.setEndpoints(entity, nodes.get(key.start), nodes.get(key.end));
                            hydrated.add(new Hydrated(edge, entity));
                            return entity;
                        });
        }
    }

    private static final class Visit {
        private final NodeKey key;
        private final Object entity;
        private final int depth;

        private Visit(NodeKey key, Object entity, int depth) {
            this.key = key;
            this.entity = entity;
            this.depth = depth;
        }
    }

    static final class NodeKey {
        final GraphEntityMapping mapping;
        final Object id;

        NodeKey(GraphEntityMapping mapping, Object entity) {
            this.mapping = mapping;
            id = mapping.idOf(entity);
        }

        NodeKey(GraphEntityMapping mapping, Object id, boolean rawId) {
            this.mapping = mapping;
            this.id = rawId ? mapping.validateId(id) : mapping.idOf(id);
        }

        boolean hasIdentity(Object entity) {
            if (entity == null || entity.getClass() != mapping.type) {
                return false;
            }
            try {
                return id.equals(mapping.idOf(entity));
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof NodeKey)) {
                return false;
            }
            NodeKey key = (NodeKey) other;
            return mapping == key.mapping && id.equals(key.id);
        }

        @Override
        public int hashCode() {
            return Objects.hash(mapping, id);
        }

        @Override
        public String toString() {
            return mapping.type.getSimpleName() + "[" + id + "]";
        }
    }

    static final class EdgeKey {
        final String name;
        final NodeKey start;
        final NodeKey end;

        EdgeKey(String name, NodeKey start, NodeKey end) {
            this.name = name;
            this.start = start;
            this.end = end;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof EdgeKey)) {
                return false;
            }
            EdgeKey key = (EdgeKey) other;
            return name.equals(key.name) && start.equals(key.start) && end.equals(key.end);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, start, end);
        }
    }
}
