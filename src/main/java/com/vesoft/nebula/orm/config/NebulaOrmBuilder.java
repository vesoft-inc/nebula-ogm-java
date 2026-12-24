package com.vesoft.nebula.orm.config;

import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.event.OgmEventListener;
import com.vesoft.nebula.orm.executor.GqlExecutor;
import com.vesoft.nebula.orm.id.IdStrategy;
import com.vesoft.nebula.orm.plugin.GqlInterceptor;
import com.vesoft.nebula.orm.session.NebulaOgmSessionFactory;
import com.vesoft.nebula.orm.type.TypeHandler;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Fluent builder for constructing a validated {@link NebulaOgmSessionFactory}.
 */
public class NebulaOrmBuilder {
    private String graph;
    private GqlExecutor executor;
    private final Set<Class<?>> mapperInterfaces = new LinkedHashSet<Class<?>>();
    private final List<String> mapperXmlResources = new ArrayList<String>();
    private final Set<Class<?>> entityTypes = new LinkedHashSet<>();
    private final TypeHandlerRegistry typeHandlers = new TypeHandlerRegistry();
    private final List<GqlInterceptor> interceptors = new ArrayList<>();
    private final List<OgmEventListener> eventListeners = new ArrayList<>();
    private final Map<Class<? extends IdStrategy>, IdStrategy> idStrategies = new LinkedHashMap<>();
    private boolean mapUnderscoreToCamelCase;
    private boolean localCacheEnabled;

    public NebulaOrmBuilder graph(String graph) {
        this.graph = graph;
        return this;
    }

    public NebulaOrmBuilder executor(GqlExecutor executor) {
        this.executor = executor;
        return this;
    }

    public NebulaOrmBuilder addMapper(Class<?> mapperInterface) {
        this.mapperInterfaces.add(Objects.requireNonNull(mapperInterface, "mapperInterface"));
        return this;
    }

    /**
     * Scan the given packages for {@code @Mapper} interfaces and register them.
     */
    public NebulaOrmBuilder scanMappers(String... basePackages) {
        Objects.requireNonNull(basePackages, "basePackages");
        for (String pkg : basePackages) {
            for (Class<?> candidate : ClasspathScanner.scan(pkg, Mapper.class)) {
                if (candidate.isInterface()) {
                    mapperInterfaces.add(candidate);
                }
            }
        }
        return this;
    }

    /**
     * Register a node or relationship entity. Register both endpoint types of each relationship.
     */
    public NebulaOrmBuilder addEntity(Class<?> entityType) {
        entityTypes.add(Objects.requireNonNull(entityType, "entityType"));
        return this;
    }

    /** Register multiple node or relationship entity classes in one call. */
    public NebulaOrmBuilder addEntities(Class<?>... types) {
        Objects.requireNonNull(types, "types");
        for (Class<?> type : types) {
            addEntity(type);
        }
        return this;
    }

    /**
     * Scan the given packages for {@code @NodeEntity} and {@code @RelationshipEntity} classes.
     */
    public NebulaOrmBuilder scanEntities(String... basePackages) {
        Objects.requireNonNull(basePackages, "basePackages");
        for (String pkg : basePackages) {
            entityTypes.addAll(
                    ClasspathScanner.scan(pkg, NodeEntity.class, RelationshipEntity.class));
        }
        return this;
    }

    /** Add a classpath XML mapper resource whose namespace is a registered mapper interface. */
    public NebulaOrmBuilder addMapperXml(String resource) {
        if (resource == null || resource.trim().isEmpty() || resource.startsWith("/")) {
            throw new IllegalArgumentException(
                    "Mapper XML resource must be a classpath-relative path");
        }
        mapperXmlResources.add(resource);
        return this;
    }

    /**
     * Register a custom global {@link TypeHandler} for the specified Java type.
     */
    public <T> NebulaOrmBuilder addTypeHandler(
            Class<T> javaType, TypeHandler<? extends T> handler) {
        typeHandlers.register(javaType, handler);
        return this;
    }

    /**
     * Register a MyBatis-style {@link GqlInterceptor} plugin around GQL execution.
     */
    public NebulaOrmBuilder addInterceptor(GqlInterceptor interceptor) {
        interceptors.add(Objects.requireNonNull(interceptor, "interceptor"));
        return this;
    }

    /**
     * Register a factory-wide {@link OgmEventListener} for save/delete lifecycle events.
     */
    public NebulaOrmBuilder addEventListener(OgmEventListener listener) {
        eventListeners.add(Objects.requireNonNull(listener, "listener"));
        return this;
    }

    /**
     * Register a stateful or pre-configured {@link IdStrategy} instance for
     * {@code @GeneratedValue}.
     */
    public NebulaOrmBuilder addIdStrategy(IdStrategy strategy) {
        Objects.requireNonNull(strategy, "strategy");
        idStrategies.put(strategy.getClass(), strategy);
        return this;
    }

    /** Enable automatic snake_case column to camelCase field mapping in query results. */
    public NebulaOrmBuilder mapUnderscoreToCamelCase(boolean enabled) {
        this.mapUnderscoreToCamelCase = enabled;
        return this;
    }

    /** Enable MyBatis-style session-scoped local query caching (evicted on every write). */
    public NebulaOrmBuilder localCacheEnabled(boolean enabled) {
        this.localCacheEnabled = enabled;
        return this;
    }

    public NebulaOgmSessionFactory build() {
        if (graph == null || graph.trim().isEmpty()) {
            throw new IllegalArgumentException("graph is required");
        }
        if (executor == null) {
            throw new IllegalArgumentException("executor is required");
        }

        NebulaOrmConfiguration configuration =
                new NebulaOrmConfiguration(
                        graph,
                        executor,
                        typeHandlers,
                        interceptors,
                        eventListeners,
                        idStrategies,
                        mapUnderscoreToCamelCase,
                        localCacheEnabled);
        Map<String, Class<?>> registered = new LinkedHashMap<String, Class<?>>();
        for (Class<?> mapperInterface : mapperInterfaces) {
            MapperAnnotationParser.parse(mapperInterface, configuration);
            registered.put(mapperInterface.getName(), mapperInterface);
        }
        Set<String> loaded = new LinkedHashSet<String>();
        for (Class<?> mapperInterface : mapperInterfaces) {
            String resource = mapperInterface.getName().replace('.', '/') + ".xml";
            loadXml(
                    resource,
                    mapperInterface.getClassLoader(),
                    false,
                    mapperInterface.getName(),
                    loaded,
                    registered,
                    configuration);
        }
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        for (String resource : mapperXmlResources) {
            loadXml(resource, loader, true, null, loaded, registered, configuration);
        }
        return NebulaOgmSessionFactory.create(configuration, entityTypes);
    }

    private void loadXml(
            String resource,
            ClassLoader loader,
            boolean required,
            String expectedNamespace,
            Set<String> loaded,
            Map<String, Class<?>> registered,
            NebulaOrmConfiguration configuration) {
        if (loader == null) {
            loader = NebulaOrmBuilder.class.getClassLoader();
        }
        try {
            Enumeration<URL> resources = loader.getResources(resource);
            if (!resources.hasMoreElements()) {
                if (required) {
                    throw new IllegalArgumentException(
                            "Mapper XML resource not found: " + resource);
                }
                return;
            }
            URL url = resources.nextElement();
            if (resources.hasMoreElements()) {
                throw new IllegalArgumentException(
                        "Multiple mapper XML resources found: " + resource);
            }
            if (loaded.add(url.toExternalForm())) {
                MapperXmlParser.parse(url, expectedNamespace, registered, configuration);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot load mapper XML resource: " + resource, e);
        }
    }
}
