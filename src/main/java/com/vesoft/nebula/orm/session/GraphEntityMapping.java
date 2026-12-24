package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.annotation.Convert;
import com.vesoft.nebula.orm.annotation.EndNode;
import com.vesoft.nebula.orm.annotation.GeneratedValue;
import com.vesoft.nebula.orm.annotation.Id;
import com.vesoft.nebula.orm.annotation.NodeEntity;
import com.vesoft.nebula.orm.annotation.PostLoad;
import com.vesoft.nebula.orm.annotation.Property;
import com.vesoft.nebula.orm.annotation.Relationship;
import com.vesoft.nebula.orm.annotation.RelationshipEntity;
import com.vesoft.nebula.orm.annotation.StartNode;
import com.vesoft.nebula.orm.annotation.Transient;
import com.vesoft.nebula.orm.annotation.Version;
import com.vesoft.nebula.orm.binding.ResultMapper;
import com.vesoft.nebula.orm.id.IdStrategy;
import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.type.TypeHandler;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

final class GraphEntityMapping {
    final Class<?> type;
    final String name;
    final String rawName;
    final boolean relationship;
    private final TypeHandlerRegistry typeHandlers;
    private final Constructor<?> constructor;
    private final Map<String, Field> properties = new TreeMap<>();
    private final Map<String, TypeHandler<?>> fieldHandlers = new HashMap<>();
    final List<GraphAssociation> associations = new ArrayList<>();
    private String idProperty;
    private IdStrategy idStrategy;
    private String versionProperty;
    private Field start;
    private Field end;

    GraphEntityMapping(Class<?> type) {
        this(type, TypeHandlerRegistry.getDefault(), Collections.emptyMap());
    }

    GraphEntityMapping(
            Class<?> type,
            TypeHandlerRegistry typeHandlers,
            Map<Class<? extends IdStrategy>, IdStrategy> idStrategies) {
        this.type = type;
        this.typeHandlers =
                typeHandlers == null ? TypeHandlerRegistry.getDefault() : typeHandlers;
        NodeEntity node = type.getAnnotation(NodeEntity.class);
        RelationshipEntity edge = type.getAnnotation(RelationshipEntity.class);
        if ((node == null) == (edge == null) || Modifier.isAbstract(type.getModifiers())) {
            throw invalid("Expected a concrete @NodeEntity or @RelationshipEntity");
        }
        relationship = edge != null;
        String explicitName = relationship ? edge.value() : node.value();
        rawName = explicitName.isEmpty() ? type.getSimpleName() : explicitName;
        name = identifier(rawName);
        try {
            constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
        } catch (NoSuchMethodException e) {
            throw invalid("A no-argument constructor is required");
        }
        for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                register(field, idStrategies);
            }
            for (Method method : current.getDeclaredMethods()) {
                if (method.isAnnotationPresent(PostLoad.class)
                        && method.getParameterCount() != 0) {
                    throw invalid(
                            "@PostLoad method must accept no parameters: " + method.getName());
                }
            }
        }
        if (relationship ? start == null || end == null : idProperty == null) {
            throw invalid(
                    relationship ? "Expected one @StartNode and one @EndNode" : "Expected one @Id");
        }
    }

    private void register(
            Field field, Map<Class<? extends IdStrategy>, IdStrategy> idStrategies) {
        boolean id = field.isAnnotationPresent(Id.class);
        GeneratedValue generatedValue = field.getAnnotation(GeneratedValue.class);
        boolean version = field.isAnnotationPresent(Version.class);
        boolean source = field.isAnnotationPresent(StartNode.class);
        boolean target = field.isAnnotationPresent(EndNode.class);
        Property property = field.getAnnotation(Property.class);
        Relationship association = field.getAnnotation(Relationship.class);
        Convert convert = field.getAnnotation(Convert.class);
        int modifiers = field.getModifiers();
        if (Modifier.isStatic(modifiers)
                || Modifier.isTransient(modifiers)
                || field.isSynthetic()
                || field.isAnnotationPresent(Transient.class)) {
            if (id || generatedValue != null || version || source || target
                    || property != null || association != null || convert != null) {
                throw invalid("Mapping annotation on excluded field " + field.getName());
            }
            return;
        }
        if (Modifier.isFinal(modifiers)) {
            throw invalid("Mapped field must be writable: " + field.getName());
        }
        field.setAccessible(true);
        if (generatedValue != null && !id) {
            throw invalid("@GeneratedValue is only valid on an @Id field: " + field.getName());
        }
        if (association != null) {
            if (relationship || id || version || source || target
                    || property != null || convert != null) {
                throw invalid("Invalid @Relationship field " + field.getName());
            }
            associations.add(new GraphAssociation(field, association));
            return;
        }
        if (source || target) {
            if (!relationship || id || version || property != null || convert != null
                    || (source && target) || (source ? start != null : end != null)) {
                throw invalid("Invalid relationship endpoint field " + field.getName());
            }
            if (source) {
                start = field;
            } else {
                end = field;
            }
            return;
        }

        TypeHandler<?> explicitHandler =
                convert == null ? null : typeHandlers.resolveHandlerClass(convert.value());
        Class<?> fieldType = TypeHandlerRegistry.boxed(field.getType());
        if (!typeHandlers.isSupportedPropertyType(
                field.getType(), field.getGenericType(), explicitHandler)) {
            throw invalid(
                    "Unsupported property type on " + field.getName() + ": " + fieldType.getName());
        }
        String propertyName = identifier(property == null ? field.getName() : property.value());
        if (properties.putIfAbsent(propertyName, field) != null) {
            throw invalid("Duplicate property " + propertyName);
        }
        if (explicitHandler != null) {
            fieldHandlers.put(propertyName, explicitHandler);
        }
        if (version) {
            if (relationship
                    || id
                    || versionProperty != null
                    || (field.getType() != Long.class && field.getType() != Integer.class)) {
                throw invalid(
                        "@Version must be a single boxed Long or Integer node property");
            }
            versionProperty = propertyName;
        }
        if (id) {
            if (relationship
                    || idProperty != null
                    || (fieldType != String.class
                            && fieldType != Long.class
                            && fieldType != Integer.class
                            && fieldType != Short.class
                            && fieldType != Byte.class)) {
                throw invalid("@Id must be a single string or integral node property");
            }
            idProperty = propertyName;
            if (generatedValue != null) {
                idStrategy = resolveIdStrategy(generatedValue.strategy(), idStrategies);
            }
        }
    }

    private IdStrategy resolveIdStrategy(
            Class<? extends IdStrategy> strategyClass,
            Map<Class<? extends IdStrategy>, IdStrategy> registered) {
        if (registered != null && registered.containsKey(strategyClass)) {
            return registered.get(strategyClass);
        }
        try {
            Constructor<? extends IdStrategy> ctor = strategyClass.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw invalid("Cannot instantiate IdStrategy " + strategyClass.getName());
        }
    }

    Map<String, Field> propertiesView() {
        return Collections.unmodifiableMap(properties);
    }

    String idProperty() {
        return idProperty;
    }

    boolean hasVersion() {
        return versionProperty != null;
    }

    String versionProperty() {
        return versionProperty;
    }

    Number readVersion(Object entity) {
        if (versionProperty == null) {
            return null;
        }
        return (Number) read(properties.get(versionProperty), entity);
    }

    void writeVersion(Object entity, long newVersion) {
        if (versionProperty == null) {
            return;
        }
        Field field = properties.get(versionProperty);
        Object value = field.getType() == Integer.class ? (int) newVersion : newVersion;
        try {
            field.set(entity, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot update @Version field " + field, e);
        }
    }

    /**
     * Generate and assign an ID when {@code @GeneratedValue} is present and current ID is unset.
     */
    void ensureId(Object entity) {
        if (relationship || idStrategy == null) {
            return;
        }
        Field idField = properties.get(idProperty);
        Object current = read(idField, entity);
        boolean unset =
                current == null
                        || (idField.getType().isPrimitive()
                                && current instanceof Number
                                && ((Number) current).longValue() == 0L);
        if (!unset) {
            return;
        }
        Object generated = idStrategy.generateId(entity);
        if (generated == null) {
            throw invalid("IdStrategy returned null for " + idField.getName());
        }
        Object converted =
                typeHandlers.fromNebulaValue(
                        generated, idField.getType(), idField.getGenericType(), null);
        try {
            idField.set(entity, converted);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot assign generated ID to " + idField, e);
        }
    }

    Class<?> startType() {
        return start.getType();
    }

    Class<?> endType() {
        return end.getType();
    }

    Object startNode(Object entity) {
        return read(start, entity);
    }

    Object endNode(Object entity) {
        return read(end, entity);
    }

    Object idOf(Object entity) {
        if (entity == null) {
            throw invalid("Relationship endpoints are required");
        }
        return validateId(read(properties.get(idProperty), entity));
    }

    Object validateId(Object id) {
        Class<?> expected = TypeHandlerRegistry.boxed(properties.get(idProperty).getType());
        if (!expected.isInstance(id)) {
            throw invalid("ID must be a non-null " + expected.getSimpleName());
        }
        return id;
    }

    String nodePattern(String variable, String parameter, Object id, Map<String, Object> values) {
        values.put(parameter, validateId(id));
        return "(" + variable + "@" + name + "{" + idProperty + ": #{" + parameter + "}})";
    }

    boolean hasFieldHandler(String graphProperty) {
        return fieldHandlers.containsKey(graphProperty);
    }

    String formatPropertyValue(String graphProperty, Object value) {
        return typeHandlers.toGqlLiteral(value, fieldHandlers.get(graphProperty));
    }

    String writeProperties(Object entity, Map<String, Object> values) {
        return writePropertiesWithOverride(entity, values, null, null);
    }

    String writePropertiesWithOverride(
            Object entity,
            Map<String, Object> values,
            String overrideProp,
            Object overrideValue) {
        StringJoiner assignments = new StringJoiner(", ", "{", "}").setEmptyValue("");
        for (Map.Entry<String, Field> entry : properties.entrySet()) {
            String key = entry.getKey();
            Object raw =
                    key.equals(overrideProp) ? overrideValue : read(entry.getValue(), entity);
            if (fieldHandlers.containsKey(key)) {
                assignments.add(key + ": " + formatPropertyValue(key, raw));
            } else {
                String parameter = "p" + values.size();
                values.put(parameter, raw);
                assignments.add(key + ": #{" + parameter + "}");
            }
        }
        return assignments.toString();
    }

    String writeSetAssignments(
            String variable,
            Object entity,
            Map<String, Object> values,
            String overrideProp,
            Object overrideValue) {
        StringJoiner assignments = new StringJoiner(", ");
        for (Map.Entry<String, Field> entry : properties.entrySet()) {
            String key = entry.getKey();
            if (key.equals(idProperty)) {
                continue;
            }
            Object raw =
                    key.equals(overrideProp) ? overrideValue : read(entry.getValue(), entity);
            if (fieldHandlers.containsKey(key)) {
                assignments.add(variable + "." + key + " = " + formatPropertyValue(key, raw));
            } else {
                String parameter = "p" + values.size();
                values.put(parameter, raw);
                assignments.add(variable + "." + key + " = #{" + parameter + "}");
            }
        }
        return assignments.toString();
    }

    void project(String variable, StringJoiner columns) {
        int index = 0;
        for (String property : properties.keySet()) {
            columns.add(variable + "." + property + " AS " + variable + index++);
        }
    }

    String queryProperty(String property) {
        String graphName = "`" + property + "`";
        String resolved = properties.containsKey(graphName) ? graphName : null;
        for (Map.Entry<String, Field> entry : properties.entrySet()) {
            if (entry.getValue().getName().equals(property)) {
                if (resolved != null && !resolved.equals(entry.getKey())) {
                    throw invalid("Ambiguous query property " + property);
                }
                resolved = entry.getKey();
            }
        }
        if (resolved == null) {
            throw invalid("Unknown query property " + property);
        }
        return resolved;
    }

    String queryProjectionAlias(String property) {
        return nodeProjectionAlias(queryProperty(property));
    }

    String idProjectionAlias() {
        return nodeProjectionAlias(idProperty);
    }

    private String nodeProjectionAlias(String graphProperty) {
        int index = 0;
        for (String property : properties.keySet()) {
            if (property.equals(graphProperty)) {
                return "n" + index;
            }
            index++;
        }
        throw invalid("Property is missing from the node projection " + graphProperty);
    }

    Object hydrate(String variable, NebulaRow row) {
        try {
            Object entity = constructor.newInstance();
            int index = 0;
            for (Map.Entry<String, Field> entry : properties.entrySet()) {
                String propertyKey = entry.getKey();
                Field field = entry.getValue();
                String column = variable + index++;
                if (!row.getValues().containsKey(column)) {
                    throw new IllegalStateException("Missing entity result column " + column);
                }
                try {
                    Object converted =
                            typeHandlers.fromNebulaValue(
                                    row.get(column),
                                    field.getType(),
                                    field.getGenericType(),
                                    fieldHandlers.get(propertyKey));
                    field.set(entity, converted);
                } catch (IllegalArgumentException | ArithmeticException e) {
                    throw new IllegalStateException(
                            "Invalid value for " + type.getName() + "." + field.getName(), e);
                }
            }
            if (!relationship) {
                idOf(entity);
                for (GraphAssociation association : associations) {
                    association.clear(entity);
                }
            }
            return entity;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot load entity " + type.getName(), e);
        }
    }

    void invokePostLoad(Object entity) {
        ResultMapper.invokePostLoad(entity);
    }

    void setEndpoints(Object entity, Object source, Object target) {
        try {
            start.set(entity, source);
            end.set(entity, target);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(
                    "Cannot set relationship endpoints for " + type.getName(), e);
        }
    }

    private static Object read(Field field, Object entity) {
        try {
            return field.get(entity);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read entity field " + field, e);
        }
    }

    static String identifier(String name) {
        if (!name.matches("[\\p{L}_][\\p{L}\\p{Nd}_]{0,126}")) {
            throw new IllegalArgumentException("Invalid graph identifier: " + name);
        }
        return "`" + name + "`";
    }

    private IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(type.getName() + ": " + message);
    }
}
