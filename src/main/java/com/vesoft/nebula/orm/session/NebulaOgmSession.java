package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.config.NebulaOrmConfiguration;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Entity persistence, ad-hoc GQL queries, streaming cursors, and MyBatis-style mappers. */
public interface NebulaOgmSession extends AutoCloseable {
    /**
     * Upsert a node and its reachable associations, or an edge between existing endpoints. Keeps
     * existing edges.
     */
    int save(Object entity);

    /**
     * Save up to the given number of hops, keeping existing edges. Use -1 for all reachable
     * associations.
     */
    int save(Object entity, int depth);

    /** Save with the default depth and the specified relationship removal behavior. */
    int save(Object entity, RelationshipSaveMode mode);

    /** Save up to the given depth with the specified relationship removal behavior. */
    int save(Object entity, int depth, RelationshipSaveMode mode);

    /**
     * Save multiple entities using the default depth and {@link RelationshipSaveMode#PRESERVE}.
     */
    int saveAll(Iterable<?> entities);

    /** Save multiple entities up to the given depth, keeping existing edges. */
    int saveAll(Iterable<?> entities, int depth);

    /** Save multiple entities up to the given depth with the specified removal behavior. */
    int saveAll(Iterable<?> entities, int depth, RelationshipSaveMode mode);

    /** Load a node and one hop of mapped associations, or return null when absent. */
    <T> T load(Class<T> nodeType, Object id);

    /** Load a node with the specified number of hops. Use -1 for all reachable associations. */
    <T> T load(Class<T> nodeType, Object id, int depth);

    /** Load all nodes of this type and one hop of mapped associations. */
    <T> List<T> loadAll(Class<T> nodeType);

    /** Load all nodes of this type with the specified number of hops from the nearest root. */
    <T> List<T> loadAll(Class<T> nodeType, int depth);

    /** Query nodes by their mapped properties and load one hop of mapped associations. */
    <T> List<T> loadAll(Class<T> nodeType, NodeQuery query);

    /** Query and page root nodes before expanding their associations to the specified depth. */
    <T> List<T> loadAll(Class<T> nodeType, NodeQuery query, int depth);

    /** Load all nodes matching the given IDs with one hop of mapped associations. */
    <T> List<T> loadAllByIds(Class<T> nodeType, Collection<?> ids);

    /** Load all nodes matching the given IDs up to the specified association depth. */
    <T> List<T> loadAllByIds(Class<T> nodeType, Collection<?> ids, int depth);

    /** Load a page of nodes along with the total matching count, expanding one hop. */
    <T> Page<T> loadPage(Class<T> nodeType, NodeQuery query);

    /** Load a page of nodes along with the total matching count, expanding to the given depth. */
    <T> Page<T> loadPage(Class<T> nodeType, NodeQuery query, int depth);

    /** Count all nodes of the given mapped type. */
    long count(Class<?> nodeType);

    /**
     * Count nodes of the given mapped type matching the filter in {@code query}.
     */
    long count(Class<?> nodeType, NodeQuery query);

    /** Return whether a node of the given type exists with the supplied primary key. */
    boolean existsById(Class<?> nodeType, Object id);

    /** Load the directed edge between the two node IDs, or return null when absent. */
    <T> T loadRelationship(Class<T> relationshipType, Object startId, Object endId);

    /** Load an edge and expand associations up to the given depth from its endpoints. */
    <T> T loadRelationship(Class<T> relationshipType, Object startId, Object endId, int depth);

    /** Delete a node or relationship by its mapped identity. */
    int delete(Object entity);

    /** Detach and delete a node together with all its incident edges. */
    int detachDelete(Object entity);

    /** Delete a node by its primary key (fails if incident edges exist). */
    int deleteById(Class<?> nodeType, Object id);

    /** Detach and delete a node by its primary key together with all incident edges. */
    int detachDeleteById(Class<?> nodeType, Object id);

    /** Delete all nodes of the given type (fails if incident edges exist). */
    int deleteAll(Class<?> nodeType);

    /** Delete all nodes of the given type, optionally detaching incident edges. */
    int deleteAll(Class<?> nodeType, boolean detach);

    /**
     * Delete all nodes of the given type matching {@code query}, optionally detaching edges.
     */
    int deleteAll(Class<?> nodeType, NodeQuery query, boolean detach);

    <T> T selectOne(String statementId, Object parameter);

    <E> List<E> selectList(String statementId, Object parameter);

    /**
     * Execute a mapped select statement as a forward-only streaming {@link Cursor}.
     */
    <E> Cursor<E> selectCursor(String statementId, Object parameter);

    int update(String statementId, Object parameter);

    <T> T getMapper(Class<T> mapperInterface);

    List<NebulaRow> rawQuery(String statementId, Object parameter);

    /**
     * Execute an ad-hoc parameterized GQL query and map each row to {@code resultType}.
     */
    <T> List<T> query(String gql, Map<String, Object> parameters, Class<T> resultType);

    /** Execute an ad-hoc parameterized GQL query expecting at most one result row. */
    <T> T queryForObject(String gql, Map<String, Object> parameters, Class<T> resultType);

    /**
     * Execute an ad-hoc parameterized GQL query and return raw {@link NebulaRow} records.
     */
    List<NebulaRow> queryRaw(String gql, Map<String, Object> parameters);

    /** Execute an ad-hoc parameterized GQL write statement and return affected count. */
    int execute(String gql, Map<String, Object> parameters);

    /**
     * Execute an ad-hoc parameterized GQL query as a forward-only streaming {@link Cursor}.
     */
    <T> Cursor<T> queryCursor(String gql, Map<String, Object> parameters, Class<T> resultType);

    /** Register an entity lifecycle event listener scoped to this session. */
    void registerEventListener(OgmEventListener listener);

    /** Remove a previously registered session-scoped event listener. */
    boolean removeEventListener(OgmEventListener listener);

    /** Clear the session-level local query cache without discarding association snapshots. */
    void clearCache();

    /** Clear both the session-level local query cache and tracked association snapshots. */
    void clear();

    NebulaOrmConfiguration getConfiguration();

    @Override
    void close();
}
