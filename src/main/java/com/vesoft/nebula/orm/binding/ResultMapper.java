package com.vesoft.nebula.orm.binding;

import com.vesoft.nebula.driver.graph.data.Edge;
import com.vesoft.nebula.driver.graph.data.NRecord;
import com.vesoft.nebula.driver.graph.data.Node;
import com.vesoft.nebula.driver.graph.data.Path;
import com.vesoft.nebula.driver.graph.data.ValueWrapper;
import com.vesoft.nebula.orm.annotation.Convert;
import com.vesoft.nebula.orm.annotation.PostLoad;
import com.vesoft.nebula.orm.annotation.Property;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.mapping.ResultMap;
import com.vesoft.nebula.orm.type.TypeHandler;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps {@link NebulaRow} results to Java scalars, Nebula native graph objects ({@link Node},
 * {@link Edge}, {@link Path}), maps, or POJO/entity instances using {@link ResultMap},
 * {@code @Property}, {@code @Convert}, camel-case conversion, and {@link TypeHandlerRegistry}.
 */
public final class ResultMapper {
    private ResultMapper() {
    }

    public static <T> List<T> mapRows(List<NebulaRow> rows, Class<T> targetType) {
        return mapRows(rows, targetType, null, TypeHandlerRegistry.getDefault(), false);
    }

    public static <T> List<T> mapRows(
            List<NebulaRow> rows,
            Class<T> targetType,
            ResultMap resultMap,
            TypeHandlerRegistry typeHandlers,
            boolean mapUnderscoreToCamelCase) {
        List<T> result = new ArrayList<T>(rows.size());
        for (NebulaRow row : rows) {
            result.add(
                    mapRow(row, targetType, resultMap, typeHandlers, mapUnderscoreToCamelCase));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    public static <T> T mapRow(
            NebulaRow row,
            Class<T> targetType,
            ResultMap resultMap,
            TypeHandlerRegistry typeHandlers,
            boolean mapUnderscoreToCamelCase) {
        final TypeHandlerRegistry registry =
                typeHandlers == null ? TypeHandlerRegistry.getDefault() : typeHandlers;
        if (targetType == null
                || targetType == Void.class
                || targetType == void.class
                || targetType == Object.class) {
            return (T) row.getValues();
        }
        Map<String, Object> values = row.getValues();
        if (Map.class.isAssignableFrom(targetType)) {
            return (T) new LinkedHashMap<String, Object>(values);
        }
        if (targetType == NebulaRow.class) {
            return (T) row;
        }
        if (isDirectValueType(targetType, registry)) {
            if (values.isEmpty()) {
                return null;
            }
            Object first = values.values().iterator().next();
            return (T) registry.fromNebulaValueLenient(first, targetType, targetType, null);
        }
        Map<String, Object> sourceValues = extractBeanSourceMap(values);
        try {
            Constructor<T> constructor = targetType.getDeclaredConstructor();
            constructor.setAccessible(true);
            T bean = constructor.newInstance();
            Map<String, Field> fieldsByPropertyName = indexFieldsByProperty(targetType);
            Map<String, Field> fieldsByFieldName = indexFieldsByName(targetType);

            for (Map.Entry<String, Object> entry : sourceValues.entrySet()) {
                String column = entry.getKey();
                Field field = null;
                TypeHandler<?> explicitHandler = null;
                if (resultMap != null) {
                    ResultMap.ResultMapping mapping = resultMap.findByColumn(column);
                    if (mapping != null) {
                        field = fieldsByFieldName.get(mapping.getProperty());
                        if (field == null) {
                            throw new IllegalStateException(
                                    "ResultMap "
                                            + resultMap.getId()
                                            + " references missing property "
                                            + mapping.getProperty()
                                            + " on "
                                            + targetType.getName());
                        }
                        if (mapping.getTypeHandlerClass() != null) {
                            explicitHandler =
                                    registry.resolveHandlerClass(mapping.getTypeHandlerClass());
                        }
                    }
                }
                if (field == null) {
                    field = fieldsByPropertyName.get(column);
                }
                if (field == null) {
                    field = fieldsByFieldName.get(column);
                }
                if (field == null && mapUnderscoreToCamelCase) {
                    field = fieldsByFieldName.get(toCamelCase(column));
                }
                if (field == null) {
                    continue;
                }
                if (explicitHandler == null && field.isAnnotationPresent(Convert.class)) {
                    explicitHandler =
                            registry.resolveHandlerClass(
                                    field.getAnnotation(Convert.class).value());
                }
                field.setAccessible(true);
                Object converted =
                        registry.fromNebulaValueLenient(
                                entry.getValue(),
                                field.getType(),
                                field.getGenericType(),
                                explicitHandler);
                field.set(bean, converted);
            }
            invokePostLoad(bean);
            return bean;
        } catch (NoSuchMethodException | InstantiationException e) {
            throw new IllegalStateException(
                    "Target type must have default constructor: " + targetType.getName(), e);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Failed to map row to type: " + targetType.getName(), e);
        }
    }

    /**
     * Invoke all {@code @PostLoad} no-argument methods declared on the entity hierarchy.
     */
    public static void invokePostLoad(Object entity) {
        if (entity == null) {
            return;
        }
        List<Class<?>> hierarchy = new ArrayList<>();
        for (Class<?> current = entity.getClass();
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            hierarchy.add(current);
        }
        for (int i = hierarchy.size() - 1; i >= 0; i--) {
            for (Method method : hierarchy.get(i).getDeclaredMethods()) {
                if (method.isAnnotationPresent(PostLoad.class)) {
                    if (method.getParameterCount() != 0) {
                        throw new IllegalStateException(
                                "@PostLoad method must accept no parameters: " + method);
                    }
                    try {
                        method.setAccessible(true);
                        method.invoke(entity);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(
                                "Failed to invoke @PostLoad callback " + method, e);
                    }
                }
            }
        }
    }

    private static Map<String, Object> extractBeanSourceMap(Map<String, Object> values) {
        if (values.size() == 1) {
            Object single = values.values().iterator().next();
            if (single instanceof Node) {
                return unwrapProperties(((Node) single).getProperties());
            }
            if (single instanceof Edge) {
                return unwrapProperties(((Edge) single).getProperties());
            }
            if (single instanceof NRecord) {
                return unwrapProperties(((NRecord) single).getValuesMap());
            }
        }
        return values;
    }

    private static Map<String, Object> unwrapProperties(Map<String, ValueWrapper> props) {
        Map<String, Object> extracted = new LinkedHashMap<>(props.size());
        for (Map.Entry<String, ValueWrapper> entry : props.entrySet()) {
            extracted.put(entry.getKey(), TypeHandlerRegistry.unwrapNebulaValue(entry.getValue()));
        }
        return extracted;
    }

    private static boolean isDirectValueType(Class<?> type, TypeHandlerRegistry registry) {
        return TypeHandlerRegistry.isBuiltInScalar(type)
                || type == Node.class
                || type == Edge.class
                || type == Path.class
                || type == NRecord.class
                || registry.getHandler(type) != null;
    }

    private static Map<String, Field> indexFieldsByName(Class<?> type) {
        Map<String, Field> fields = new LinkedHashMap<>();
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                fields.putIfAbsent(field.getName(), field);
            }
        }
        return fields;
    }

    private static Map<String, Field> indexFieldsByProperty(Class<?> type) {
        Map<String, Field> fields = new LinkedHashMap<>();
        for (Class<?> current = type;
                current != null && current != Object.class;
                current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                Property property = field.getAnnotation(Property.class);
                if (property != null && !property.value().isEmpty()) {
                    fields.putIfAbsent(property.value(), field);
                }
            }
        }
        return fields;
    }

    static String toCamelCase(String column) {
        if (column == null || column.indexOf('_') < 0) {
            return column;
        }
        StringBuilder result = new StringBuilder(column.length());
        boolean upperNext = false;
        for (int i = 0; i < column.length(); i++) {
            char ch = column.charAt(i);
            if (ch == '_') {
                upperNext = result.length() > 0;
            } else if (upperNext) {
                result.append(Character.toUpperCase(ch));
                upperNext = false;
            } else {
                result.append(Character.toLowerCase(ch));
            }
        }
        return result.toString();
    }
}
