package com.vesoft.nebula.orm.config;

import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.executor.GqlExecutor;
import com.vesoft.nebula.orm.executor.InterceptingGqlExecutor;
import com.vesoft.nebula.orm.id.IdStrategy;
import com.vesoft.nebula.orm.mapping.MappedStatement;
import com.vesoft.nebula.orm.mapping.ResultMap;
import com.vesoft.nebula.orm.plugin.GqlInterceptor;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Central immutable-after-build configuration shared across sessions of one factory. */
public class NebulaOrmConfiguration {
    private final String graph;
    private final GqlExecutor executor;
    private final InterceptingGqlExecutor interceptingExecutor;
    private final TypeHandlerRegistry typeHandlers;
    private final List<GqlInterceptor> interceptors;
    private final List<OgmEventListener> eventListeners;
    private final Map<Class<? extends IdStrategy>, IdStrategy> idStrategies;
    private final boolean mapUnderscoreToCamelCase;
    private final boolean localCacheEnabled;
    private final Map<String, MappedStatement> mappedStatements =
            new LinkedHashMap<String, MappedStatement>();
    private final Map<String, ResultMap> resultMaps = new LinkedHashMap<String, ResultMap>();

    public NebulaOrmConfiguration(String graph, GqlExecutor executor) {
        this(
                graph,
                executor,
                new TypeHandlerRegistry(),
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.emptyMap(),
                false,
                false);
    }

    public NebulaOrmConfiguration(
            String graph,
            GqlExecutor executor,
            TypeHandlerRegistry typeHandlers,
            List<GqlInterceptor> interceptors,
            List<OgmEventListener> eventListeners,
            Map<Class<? extends IdStrategy>, IdStrategy> idStrategies,
            boolean mapUnderscoreToCamelCase,
            boolean localCacheEnabled) {
        this.graph = Objects.requireNonNull(graph, "graph");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.typeHandlers =
                typeHandlers == null ? new TypeHandlerRegistry() : typeHandlers;
        this.interceptors =
                interceptors == null
                        ? Collections.emptyList()
                        : Collections.unmodifiableList(new ArrayList<>(interceptors));
        this.eventListeners =
                eventListeners == null
                        ? Collections.emptyList()
                        : Collections.unmodifiableList(new ArrayList<>(eventListeners));
        this.idStrategies =
                idStrategies == null
                        ? Collections.emptyMap()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(idStrategies));
        this.mapUnderscoreToCamelCase = mapUnderscoreToCamelCase;
        this.localCacheEnabled = localCacheEnabled;
        this.interceptingExecutor = new InterceptingGqlExecutor(this.executor, this.interceptors);
    }

    public String getGraph() {
        return graph;
    }

    public GqlExecutor getExecutor() {
        return executor;
    }

    public InterceptingGqlExecutor getInterceptingExecutor() {
        return interceptingExecutor;
    }

    public TypeHandlerRegistry getTypeHandlers() {
        return typeHandlers;
    }

    public List<GqlInterceptor> getInterceptors() {
        return interceptors;
    }

    public List<OgmEventListener> getEventListeners() {
        return eventListeners;
    }

    public Map<Class<? extends IdStrategy>, IdStrategy> getIdStrategies() {
        return idStrategies;
    }

    public boolean isMapUnderscoreToCamelCase() {
        return mapUnderscoreToCamelCase;
    }

    public boolean isLocalCacheEnabled() {
        return localCacheEnabled;
    }

    public void addMappedStatement(MappedStatement statement) {
        if (mappedStatements.putIfAbsent(statement.getId(), statement) != null) {
            throw new IllegalArgumentException(
                    "Duplicate mapped statement: " + statement.getId());
        }
    }

    public MappedStatement getMappedStatement(String id) {
        MappedStatement statement = mappedStatements.get(id);
        if (statement == null) {
            throw new IllegalArgumentException("No mapped statement found for id: " + id);
        }
        return statement;
    }

    public boolean hasMappedStatement(String id) {
        return mappedStatements.containsKey(id);
    }

    public void addResultMap(ResultMap resultMap) {
        if (resultMaps.putIfAbsent(resultMap.getId(), resultMap) != null) {
            throw new IllegalArgumentException("Duplicate resultMap: " + resultMap.getId());
        }
    }

    public ResultMap getResultMap(String id) {
        return resultMaps.get(id);
    }
}
