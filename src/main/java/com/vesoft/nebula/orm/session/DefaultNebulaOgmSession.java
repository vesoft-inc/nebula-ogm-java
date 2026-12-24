package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.binding.GqlTemplateEngine;
import com.vesoft.nebula.orm.binding.MapperProxyFactory;
import com.vesoft.nebula.orm.binding.ParamNameResolver;
import com.vesoft.nebula.orm.binding.ResultMapper;
import com.vesoft.nebula.orm.config.NebulaOrmConfiguration;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.mapping.MappedStatement;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

class DefaultNebulaOgmSession implements NebulaOgmSession {
    private final NebulaOrmConfiguration configuration;
    private final GraphEntityOperations entities;
    private final MapperProxyFactory mapperProxyFactory = new MapperProxyFactory();
    private final AssociationSnapshots snapshots = new AssociationSnapshots();
    private final List<OgmEventListener> sessionListeners = new ArrayList<>();
    private final Map<String, List<NebulaRow>> localCache = new HashMap<>();

    private final GraphEntityOperations.SessionGateway gateway = new LocalSessionGateway();

    private final class LocalSessionGateway implements GraphEntityOperations.SessionGateway {
        @Override
        public List<NebulaRow> query(String gql) {
            return executeQuery(gql, null);
        }

        @Override
        public int update(String gql) {
            return executeUpdate(gql, null);
        }
    }

    DefaultNebulaOgmSession(NebulaOrmConfiguration configuration, GraphEntityOperations entities) {
        this.configuration = configuration;
        this.entities = entities;
    }

    @Override
    public int save(Object entity) {
        return save(entity, RelationshipSaveMode.PRESERVE);
    }

    @Override
    public int save(Object entity, int depth) {
        return save(entity, depth, RelationshipSaveMode.PRESERVE);
    }

    @Override
    public int save(Object entity, RelationshipSaveMode mode) {
        return entities.save(entity, mode, snapshots, gateway, allListeners());
    }

    @Override
    public int save(Object entity, int depth, RelationshipSaveMode mode) {
        return entities.save(entity, depth, mode, snapshots, gateway, allListeners());
    }

    @Override
    public int saveAll(Iterable<?> entitiesToSave) {
        return entities.saveAll(
                entitiesToSave,
                null,
                RelationshipSaveMode.PRESERVE,
                snapshots,
                gateway,
                allListeners());
    }

    @Override
    public int saveAll(Iterable<?> entitiesToSave, int depth) {
        return saveAll(entitiesToSave, depth, RelationshipSaveMode.PRESERVE);
    }

    @Override
    public int saveAll(Iterable<?> entitiesToSave, int depth, RelationshipSaveMode mode) {
        return entities.saveAll(entitiesToSave, depth, mode, snapshots, gateway, allListeners());
    }

    @Override
    public <T> T load(Class<T> nodeType, Object id) {
        return load(nodeType, id, 1);
    }

    @Override
    public <T> T load(Class<T> nodeType, Object id, int depth) {
        return entities.load(nodeType, id, depth, snapshots, gateway);
    }

    @Override
    public <T> List<T> loadAll(Class<T> nodeType) {
        return loadAll(nodeType, 1);
    }

    @Override
    public <T> List<T> loadAll(Class<T> nodeType, int depth) {
        return loadAll(nodeType, NodeQuery.ALL, depth);
    }

    @Override
    public <T> List<T> loadAll(Class<T> nodeType, NodeQuery query) {
        return loadAll(nodeType, query, 1);
    }

    @Override
    public <T> List<T> loadAll(Class<T> nodeType, NodeQuery query, int depth) {
        return entities.loadAll(nodeType, query, depth, snapshots, gateway);
    }

    @Override
    public <T> List<T> loadAllByIds(Class<T> nodeType, Collection<?> ids) {
        return loadAllByIds(nodeType, ids, 1);
    }

    @Override
    public <T> List<T> loadAllByIds(Class<T> nodeType, Collection<?> ids, int depth) {
        return entities.loadAllByIds(nodeType, ids, depth, snapshots, gateway);
    }

    @Override
    public <T> Page<T> loadPage(Class<T> nodeType, NodeQuery query) {
        return loadPage(nodeType, query, 1);
    }

    @Override
    public <T> Page<T> loadPage(Class<T> nodeType, NodeQuery query, int depth) {
        return entities.loadPage(nodeType, query, depth, snapshots, gateway);
    }

    @Override
    public long count(Class<?> nodeType) {
        return count(nodeType, NodeQuery.ALL);
    }

    @Override
    public long count(Class<?> nodeType, NodeQuery query) {
        return entities.count(nodeType, query, gateway);
    }

    @Override
    public boolean existsById(Class<?> nodeType, Object id) {
        return entities.existsById(nodeType, id, gateway);
    }

    @Override
    public <T> T loadRelationship(Class<T> relationshipType, Object startId, Object endId) {
        return loadRelationship(relationshipType, startId, endId, 0);
    }

    @Override
    public <T> T loadRelationship(
            Class<T> relationshipType, Object startId, Object endId, int depth) {
        return entities.loadRelationship(
                relationshipType, startId, endId, depth, snapshots, gateway);
    }

    @Override
    public int delete(Object entity) {
        return entities.delete(entity, false, snapshots, gateway, allListeners());
    }

    @Override
    public int detachDelete(Object entity) {
        return entities.delete(entity, true, snapshots, gateway, allListeners());
    }

    @Override
    public int deleteById(Class<?> nodeType, Object id) {
        return entities.deleteById(nodeType, id, false, snapshots, gateway);
    }

    @Override
    public int detachDeleteById(Class<?> nodeType, Object id) {
        return entities.deleteById(nodeType, id, true, snapshots, gateway);
    }

    @Override
    public int deleteAll(Class<?> nodeType) {
        return deleteAll(nodeType, false);
    }

    @Override
    public int deleteAll(Class<?> nodeType, boolean detach) {
        return deleteAll(nodeType, NodeQuery.ALL, detach);
    }

    @Override
    public int deleteAll(Class<?> nodeType, NodeQuery query, boolean detach) {
        return entities.deleteAll(nodeType, query, detach, snapshots, gateway);
    }

    @Override
    public <T> T selectOne(String statementId, Object parameter) {
        List<T> list = selectList(statementId, parameter);
        if (list.size() > 1) {
            throw new IllegalStateException(
                    "Expected at most one result for " + statementId + ", got " + list.size());
        }
        return list.isEmpty() ? null : list.get(0);
    }

    @Override
    public <E> List<E> selectList(String statementId, Object parameter) {
        MappedStatement statement = configuration.getMappedStatement(statementId);
        List<NebulaRow> rows = rawQuery(statementId, parameter);
        @SuppressWarnings("unchecked")
        Class<E> targetType = (Class<E>) statement.getResultType();
        return ResultMapper.mapRows(
                rows,
                targetType,
                statement.getResultMap(),
                configuration.getTypeHandlers(),
                configuration.isMapUnderscoreToCamelCase());
    }

    @Override
    public <E> Cursor<E> selectCursor(String statementId, Object parameter) {
        MappedStatement statement = configuration.getMappedStatement(statementId);
        String gql = render(statement.getGql(), parameter);
        @SuppressWarnings("unchecked")
        Class<E> targetType = (Class<E>) statement.getResultType();
        Cursor<NebulaRow> rawCursor =
                configuration
                        .getInterceptingExecutor()
                        .stream(configuration.getGraph(), gql, statementId);
        return DefaultCursor.map(
                rawCursor,
            row ->
                        ResultMapper.mapRow(
                                row,
                                targetType,
                                statement.getResultMap(),
                                configuration.getTypeHandlers(),
                                configuration.isMapUnderscoreToCamelCase()));
    }

    @Override
    public int update(String statementId, Object parameter) {
        MappedStatement statement = configuration.getMappedStatement(statementId);
        String gql = render(statement.getGql(), parameter);
        return executeUpdate(gql, statementId);
    }

    @Override
    public <T> T getMapper(Class<T> mapperInterface) {
        return mapperProxyFactory.newInstance(mapperInterface, this);
    }

    @Override
    public List<NebulaRow> rawQuery(String statementId, Object parameter) {
        MappedStatement statement = configuration.getMappedStatement(statementId);
        String gql = render(statement.getGql(), parameter);
        return executeQuery(gql, statementId);
    }

    @Override
    public <T> List<T> query(String gql, Map<String, Object> parameters, Class<T> resultType) {
        List<NebulaRow> rows = queryRaw(gql, parameters);
        return ResultMapper.mapRows(
                rows,
                resultType,
                null,
                configuration.getTypeHandlers(),
                configuration.isMapUnderscoreToCamelCase());
    }

    @Override
    public <T> T queryForObject(String gql, Map<String, Object> parameters, Class<T> resultType) {
        List<T> rows = query(gql, parameters, resultType);
        if (rows.size() > 1) {
            throw new IllegalStateException(
                    "Expected at most one result for ad-hoc query, got " + rows.size());
        }
        return rows.isEmpty() ? null : rows.get(0);
    }

    @Override
    public List<NebulaRow> queryRaw(String gql, Map<String, Object> parameters) {
        Objects.requireNonNull(gql, "gql");
        String rendered = render(gql, parameters);
        return executeQuery(rendered, null);
    }

    @Override
    public int execute(String gql, Map<String, Object> parameters) {
        Objects.requireNonNull(gql, "gql");
        String rendered = render(gql, parameters);
        return executeUpdate(rendered, null);
    }

    @Override
    public <T> Cursor<T> queryCursor(
            String gql, Map<String, Object> parameters, Class<T> resultType) {
        Objects.requireNonNull(gql, "gql");
        String rendered = render(gql, parameters);
        Cursor<NebulaRow> rawCursor =
                configuration
                        .getInterceptingExecutor()
                        .stream(configuration.getGraph(), rendered, null);
        return DefaultCursor.map(
                rawCursor,
            row ->
                        ResultMapper.mapRow(
                                row,
                                resultType,
                                null,
                                configuration.getTypeHandlers(),
                                configuration.isMapUnderscoreToCamelCase()));
    }

    @Override
    public void registerEventListener(OgmEventListener listener) {
        sessionListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    @Override
    public boolean removeEventListener(OgmEventListener listener) {
        return sessionListeners.remove(listener);
    }

    @Override
    public void clearCache() {
        localCache.clear();
    }

    @Override
    public void clear() {
        localCache.clear();
        snapshots.clear();
    }

    @Override
    public NebulaOrmConfiguration getConfiguration() {
        return configuration;
    }

    @Override
    public void close() {
        clear();
    }

    private List<NebulaRow> executeQuery(String gql, String statementId) {
        if (configuration.isLocalCacheEnabled()) {
            String cacheKey = configuration.getGraph() + "::" + gql;
            List<NebulaRow> cached = localCache.get(cacheKey);
            if (cached != null) {
                return cached;
            }
            List<NebulaRow> rows =
                    configuration
                            .getInterceptingExecutor()
                            .query(configuration.getGraph(), gql, statementId);
            localCache.put(cacheKey, Collections.unmodifiableList(new ArrayList<>(rows)));
            return rows;
        }
        return configuration
                .getInterceptingExecutor()
                .query(configuration.getGraph(), gql, statementId);
    }

    private int executeUpdate(String gql, String statementId) {
        localCache.clear();
        return configuration
                .getInterceptingExecutor()
                .update(configuration.getGraph(), gql, statementId);
    }

    private List<OgmEventListener> allListeners() {
        List<OgmEventListener> factoryListeners = configuration.getEventListeners();
        if (factoryListeners.isEmpty() && sessionListeners.isEmpty()) {
            return Collections.emptyList();
        }
        List<OgmEventListener> combined =
                new ArrayList<>(factoryListeners.size() + sessionListeners.size());
        combined.addAll(factoryListeners);
        combined.addAll(sessionListeners);
        return combined;
    }

    private String render(String template, Object parameter) {
        Map<String, Object> params = ParamNameResolver.toParameterMap(parameter);
        return GqlTemplateEngine.render(template, params, configuration.getTypeHandlers());
    }
}
