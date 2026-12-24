package com.vesoft.nebula.orm.binding;

import com.vesoft.nebula.orm.config.NebulaOrmConfiguration;
import com.vesoft.nebula.orm.mapping.MappedStatement;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.mapping.SqlCommandType;
import com.vesoft.nebula.orm.session.Cursor;
import com.vesoft.nebula.orm.session.NebulaOgmSession;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

class MapperProxy<T> implements InvocationHandler {
    private static final int ALLOWED_MODES =
            MethodHandles.Lookup.PRIVATE
                    | MethodHandles.Lookup.PROTECTED
                    | MethodHandles.Lookup.PACKAGE
                    | MethodHandles.Lookup.PUBLIC;

    private final Class<T> mapperInterface;
    private final NebulaOgmSession session;

    MapperProxy(Class<T> mapperInterface, NebulaOgmSession session) {
        this.mapperInterface = mapperInterface;
        this.session = session;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (Object.class.equals(method.getDeclaringClass())) {
            return method.invoke(this, args);
        }
        if (method.isDefault()) {
            return invokeDefaultMethod(proxy, method, args);
        }
        String statementId = mapperInterface.getName() + "." + method.getName();
        Map<String, Object> namedArgs = ParamNameResolver.resolve(method, args);
        NebulaOrmConfiguration config = session.getConfiguration();
        MappedStatement statement = config.getMappedStatement(statementId);

        if (statement.getCommandType() == SqlCommandType.SELECT) {
            return executeSelect(method, statementId, statement, namedArgs, config);
        }

        int affected = session.update(statementId, namedArgs);
        return convertUpdateReturn(method.getReturnType(), affected);
    }

    private Object executeSelect(
            Method method,
            String statementId,
            MappedStatement statement,
            Map<String, Object> namedArgs,
            NebulaOrmConfiguration config) {
        Class<?> returnType = method.getReturnType();
        if (Cursor.class.equals(returnType)) {
            return session.selectCursor(statementId, namedArgs);
        }
        if (Collection.class.isAssignableFrom(returnType)) {
            List<NebulaRow> rows = session.rawQuery(statementId, namedArgs);
            Class<?> itemType = extractSingleTypeArg(method);
            List<?> mapped =
                    ResultMapper.mapRows(
                            rows,
                            itemType,
                            statement.getResultMap(),
                            config.getTypeHandlers(),
                            config.isMapUnderscoreToCamelCase());
            if (Set.class.isAssignableFrom(returnType)) {
                return new LinkedHashSet<>(mapped);
            }
            return mapped;
        }
        if (Optional.class.equals(returnType)) {
            List<NebulaRow> rows = session.rawQuery(statementId, namedArgs);
            if (rows.size() > 1) {
                throw new IllegalStateException(
                        "Expected at most one result for " + statementId + ", got " + rows.size());
            }
            if (rows.isEmpty()) {
                return Optional.empty();
            }
            Class<?> itemType = extractSingleTypeArg(method);
            Object mapped =
                    ResultMapper.mapRow(
                            rows.get(0),
                            itemType,
                            statement.getResultMap(),
                            config.getTypeHandlers(),
                            config.isMapUnderscoreToCamelCase());
            return Optional.ofNullable(mapped);
        }
        List<NebulaRow> rows = session.rawQuery(statementId, namedArgs);
        if (rows.size() > 1) {
            throw new IllegalStateException(
                    "Expected at most one result for " + statementId + ", got " + rows.size());
        }
        if (rows.isEmpty()) {
            return defaultEmptyReturn(returnType);
        }
        return ResultMapper.mapRow(
                rows.get(0),
                returnType,
                statement.getResultMap(),
                config.getTypeHandlers(),
                config.isMapUnderscoreToCamelCase());
    }

    private static Object convertUpdateReturn(Class<?> returnType, int affected) {
        if (returnType == void.class || returnType == Void.class) {
            return null;
        }
        if (returnType == boolean.class || returnType == Boolean.class) {
            return affected > 0;
        }
        if (returnType == long.class || returnType == Long.class) {
            return (long) affected;
        }
        return affected;
    }

    private static Object defaultEmptyReturn(Class<?> returnType) {
        if (returnType == boolean.class) {
            return Boolean.FALSE;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == double.class) {
            return 0.0;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        return null;
    }

    private static Class<?> extractSingleTypeArg(Method method) {
        Type genericType = method.getGenericReturnType();
        if (!(genericType instanceof ParameterizedType)) {
            return Object.class;
        }
        Type item = ((ParameterizedType) genericType).getActualTypeArguments()[0];
        if (item instanceof Class<?>) {
            return (Class<?>) item;
        }
        if (item instanceof ParameterizedType) {
            Type raw = ((ParameterizedType) item).getRawType();
            if (raw instanceof Class<?>) {
                return (Class<?>) raw;
            }
        }
        return Object.class;
    }

    private static Object invokeDefaultMethod(Object proxy, Method method, Object[] args)
            throws Throwable {
        Class<?> declaringClass = method.getDeclaringClass();
        Constructor<MethodHandles.Lookup> constructor =
                MethodHandles.Lookup.class.getDeclaredConstructor(Class.class, int.class);
        constructor.setAccessible(true);
        MethodHandles.Lookup lookup = constructor.newInstance(declaringClass, ALLOWED_MODES);
        return lookup.unreflectSpecial(method, declaringClass)
                .bindTo(proxy)
                .invokeWithArguments(args);
    }
}
