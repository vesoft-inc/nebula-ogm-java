package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.session.GraphTraversal.EdgeKey;
import com.vesoft.nebula.orm.session.GraphTraversal.NodeKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Records the edges seen in each loaded field of an entity instance in this session. */
final class AssociationSnapshots {
    private final Map<Object, Map<GraphAssociation, Snapshot>> byEntity = new IdentityHashMap<>();
    private final Map<EdgeKey, Set<Snapshot>> byEdge = new HashMap<>();

    void register(Snapshot snapshot, Set<EdgeKey> loaded) {
        byEntity.computeIfAbsent(snapshot.entity, ignored -> new HashMap<>())
                .put(snapshot.association, snapshot);
        for (EdgeKey edge : loaded) {
            record(snapshot, edge);
        }
    }

    Snapshot find(Object entity, NodeKey key, GraphAssociation association) {
        Snapshot snapshot = byEntity.getOrDefault(entity, Collections.emptyMap()).get(association);
        return snapshot != null && snapshot.owner.equals(key) ? snapshot : null;
    }

    void record(Snapshot snapshot, EdgeKey edge) {
        if (snapshot.edges.add(edge)) {
            byEdge.computeIfAbsent(edge, ignored -> new HashSet<>()).add(snapshot);
        }
    }

    Set<Snapshot> forget(EdgeKey edge) {
        Set<Snapshot> affected = byEdge.remove(edge);
        if (affected == null) {
            return Collections.emptySet();
        }
        for (Snapshot snapshot : affected) {
            snapshot.edges.remove(edge);
        }
        return affected;
    }

    /** Forget all tracked snapshots and incident edges associated with a deleted node identity. */
    void forgetNode(NodeKey nodeKey) {
        List<EdgeKey> incident = new ArrayList<>();
        for (EdgeKey edge : byEdge.keySet()) {
            if (edge.start.equals(nodeKey) || edge.end.equals(nodeKey)) {
                incident.add(edge);
            }
        }
        for (EdgeKey edge : incident) {
            forget(edge);
        }
        Iterator<Map.Entry<Object, Map<GraphAssociation, Snapshot>>> it =
                byEntity.entrySet().iterator();
        while (it.hasNext()) {
            Map<GraphAssociation, Snapshot> map = it.next().getValue();
            map.values().removeIf(snapshot -> snapshot.owner.equals(nodeKey));
            if (map.isEmpty()) {
                it.remove();
            }
        }
    }

    void clear() {
        byEntity.clear();
        byEdge.clear();
    }

    static final class Snapshot {
        final NodeKey owner;
        final Object entity;
        final GraphAssociation association;
        final Set<EdgeKey> edges = new LinkedHashSet<>();

        Snapshot(NodeKey owner, Object entity, GraphAssociation association) {
            this.owner = owner;
            this.entity = entity;
            this.association = association;
        }
    }
}
