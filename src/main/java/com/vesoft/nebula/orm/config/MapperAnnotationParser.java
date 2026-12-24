package com.vesoft.nebula.orm.config;

import com.vesoft.nebula.orm.annotation.Delete;
import com.vesoft.nebula.orm.annotation.Insert;
import com.vesoft.nebula.orm.annotation.Mapper;
import com.vesoft.nebula.orm.annotation.Select;
import com.vesoft.nebula.orm.annotation.Update;
import com.vesoft.nebula.orm.mapping.MappedStatement;
import com.vesoft.nebula.orm.mapping.SqlCommandType;
import com.vesoft.nebula.orm.session.Cursor;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Optional;

final class MapperAnnotationParser {
    private MapperAnnotationParser() {
    }

    static void parse(Class<?> mapperInterface, NebulaOrmConfiguration configuration) {
        if (!mapperInterface.isInterface()) {
            throw new IllegalArgumentException(
                    "Mapper must be an interface: " + mapperInterface.getName());
        }
        if (!mapperInterface.isAnnotationPresent(Mapper.class)) {
            throw new IllegalArgumentException(
                    "Mapper missing @Mapper annotation: " + mapperInterface.getName());
        }
        for (Method method : mapperInterface.getMethods()) {
            if (method.isDefault() || method.isBridge() || method.isSynthetic()) {
                continue;
            }
            MappedStatement statement = parseMethod(mapperInterface, method);
            if (statement != null) {
                configuration.addMappedStatement(statement);
            }
        }
    }

    private static MappedStatement parseMethod(Class<?> mapperInterface, Method method) {
        int annotationCount = 0;
        if (method.isAnnotationPresent(Select.class)) {
            annotationCount++;
        }
        if (method.isAnnotationPresent(Insert.class)) {
            annotationCount++;
        }
        if (method.isAnnotationPresent(Update.class)) {
            annotationCount++;
        }
        if (method.isAnnotationPresent(Delete.class)) {
            annotationCount++;
        }
        if (annotationCount > 1) {
            throw new IllegalArgumentException(
                    "Multiple GQL statement annotations on method: "
                            + mapperInterface.getName()
                            + "."
                            + method.getName());
        }
        String statementId = mapperInterface.getName() + "." + method.getName();
        if (method.isAnnotationPresent(Select.class)) {
            return new MappedStatement(
                    statementId,
                    SqlCommandType.SELECT,
                    method.getAnnotation(Select.class).value(),
                    resultType(method));
        }
        if (method.isAnnotationPresent(Insert.class)) {
            return new MappedStatement(
                    statementId,
                    SqlCommandType.INSERT,
                    method.getAnnotation(Insert.class).value(),
                    Integer.class);
        }
        if (method.isAnnotationPresent(Update.class)) {
            return new MappedStatement(
                    statementId,
                    SqlCommandType.UPDATE,
                    method.getAnnotation(Update.class).value(),
                    Integer.class);
        }
        if (method.isAnnotationPresent(Delete.class)) {
            return new MappedStatement(
                    statementId,
                    SqlCommandType.DELETE,
                    method.getAnnotation(Delete.class).value(),
                    Integer.class);
        }
        return null;
    }

    static Class<?> resultType(Method method) {
        Class<?> returnType = method.getReturnType();
        if (Collection.class.isAssignableFrom(returnType)
                || Optional.class.equals(returnType)
                || Cursor.class.equals(returnType)) {
            Type type = method.getGenericReturnType();
            if (type instanceof ParameterizedType) {
                Type item = ((ParameterizedType) type).getActualTypeArguments()[0];
                if (item instanceof Class<?>) {
                    return (Class<?>) item;
                }
                if (item instanceof ParameterizedType) {
                    Type raw = ((ParameterizedType) item).getRawType();
                    if (raw instanceof Class<?>) {
                        return (Class<?>) raw;
                    }
                }
            }
            return Object.class;
        }
        return returnType;
    }
}
