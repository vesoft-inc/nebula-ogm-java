package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.driver.graph.data.EmbeddingVector;
import com.vesoft.nebula.driver.graph.data.NDuration;
import com.vesoft.nebula.orm.annotation.VectorField;
import com.vesoft.nebula.orm.config.NebulaOrmConfiguration;
import com.vesoft.nebula.orm.executor.InMemoryGqlExecutor;
import com.vesoft.nebula.orm.type.TypeHandlerRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetTime;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;

/**
 * Generates NebulaGraph 5.x {@code CREATE GRAPH TYPE} DDL statements from registered
 * {@code @NodeEntity} and {@code @RelationshipEntity} classes.
 */
public final class GraphSchemaGenerator {
    private GraphSchemaGenerator() {
    }

    /**
     * Generate a {@code CREATE GRAPH TYPE IF NOT EXISTS} statement from entity classes.
     */
    public static String generateGraphTypeDdl(String graphTypeName, Class<?>... entityTypes) {
        return generateGraphTypeDdl(graphTypeName, Arrays.asList(entityTypes));
    }

    /**
     * Generate a {@code CREATE GRAPH TYPE IF NOT EXISTS} statement from entity classes.
     */
    public static String generateGraphTypeDdl(
            String graphTypeName, Collection<Class<?>> entityTypes) {
        NebulaOrmConfiguration config =
                new NebulaOrmConfiguration("schema_preview", new InMemoryGqlExecutor());
        GraphEntityOperations operations = new GraphEntityOperations(config, entityTypes);
        return generateGraphTypeDdl(graphTypeName, operations);
    }

    static String generateGraphTypeDdl(String graphTypeName, GraphEntityOperations operations) {
        final String safeName = GraphEntityMapping.identifier(graphTypeName);
        StringJoiner body = new StringJoiner(",\n  ", "{\n  ", "\n}").setEmptyValue("{}");
        Map<String, String> edgeDefinitions = new LinkedHashMap<>();

        for (GraphEntityMapping mapping : operations.allMappings()) {
            if (!mapping.relationship) {
                body.add(renderNodeDefinition(mapping));
            }
        }
        for (GraphEntityMapping mapping : operations.allMappings()) {
            if (mapping.relationship) {
                GraphEntityMapping start = operations.mapping(mapping.startType());
                GraphEntityMapping end = operations.mapping(mapping.endType());
                String key = edgeSignature(mapping.name, start.name, end.name);
                edgeDefinitions.put(key, renderEdgeDefinition(mapping, start, end));
            }
        }
        for (GraphEntityMapping mapping : operations.allMappings()) {
            if (mapping.relationship) {
                continue;
            }
            for (GraphAssociation association : mapping.associations) {
                if (association.edge != null) {
                    continue;
                }
                GraphEntityMapping start = association.outgoing ? mapping : association.target;
                GraphEntityMapping end = association.outgoing ? association.target : mapping;
                String key = edgeSignature(association.name, start.name, end.name);
                edgeDefinitions.putIfAbsent(
                        key,
                        "EDGE "
                                + association.name
                                + " ("
                                + start.name
                                + ")-[:"
                                + association.name
                                + "]->("
                                + end.name
                                + ")");
            }
        }
        for (String edgeDef : edgeDefinitions.values()) {
            body.add(edgeDef);
        }
        return "CREATE GRAPH TYPE IF NOT EXISTS " + safeName + " AS " + body;
    }

    private static String edgeSignature(String edgeName, String startName, String endName) {
        return edgeName + "|" + startName + "->" + endName;
    }

    private static String renderNodeDefinition(GraphEntityMapping mapping) {
        StringJoiner props = new StringJoiner(", ", "{", "}");
        for (Map.Entry<String, Field> entry : mapping.propertiesView().entrySet()) {
            String column = entry.getKey();
            Field field = entry.getValue();
            StringBuilder definition =
                    new StringBuilder(column).append(' ').append(nebulaTypeFor(field));
            if (column.equals(mapping.idProperty())) {
                definition.append(" PRIMARY KEY");
            }
            props.add(definition.toString());
        }
        return "NODE " + mapping.name + " (LABEL " + mapping.name + " " + props + ")";
    }

    private static String renderEdgeDefinition(
            GraphEntityMapping mapping, GraphEntityMapping start, GraphEntityMapping end) {
        StringJoiner props = new StringJoiner(", ", " {", "}").setEmptyValue("");
        for (Map.Entry<String, Field> entry : mapping.propertiesView().entrySet()) {
            props.add(entry.getKey() + " " + nebulaTypeFor(entry.getValue()));
        }
        return "EDGE "
                + mapping.name
                + " ("
                + start.name
                + ")-[:"
                + mapping.name
                + props
                + "]->("
                + end.name
                + ")";
    }

    private static String nebulaTypeFor(Field field) {
        Class<?> raw = TypeHandlerRegistry.boxed(field.getType());
        if (raw == EmbeddingVector.class) {
            VectorField vectorField = field.getAnnotation(VectorField.class);
            if (vectorField == null || vectorField.dim() < 1) {
                throw new IllegalArgumentException(
                        "EmbeddingVector field "
                                + field.getName()
                                + " requires @VectorField(dim = ...) for DDL generation");
            }
            return "VECTOR<" + vectorField.dim() + ", FLOAT>";
        }
        return nebulaTypeFor(raw, field.getGenericType());
    }

    private static String nebulaTypeFor(Class<?> raw, Type genericType) {
        Class<?> type = TypeHandlerRegistry.boxed(raw);
        if (type == String.class || type == UUID.class || type.isEnum()) {
            return "STRING";
        }
        if (type == Boolean.class) {
            return "BOOL";
        }
        if (type == Byte.class) {
            return "INT8";
        }
        if (type == Short.class) {
            return "INT16";
        }
        if (type == Integer.class) {
            return "INT32";
        }
        if (type == Long.class || type == BigInteger.class) {
            return "INT64";
        }
        if (type == Float.class) {
            return "FLOAT32";
        }
        if (type == Double.class) {
            return "FLOAT64";
        }
        if (type == BigDecimal.class) {
            return "DECIMAL";
        }
        if (type == LocalDate.class) {
            return "DATE";
        }
        if (type == LocalTime.class) {
            return "LOCAL TIME";
        }
        if (type == LocalDateTime.class) {
            return "LOCAL DATETIME";
        }
        if (type == OffsetTime.class) {
            return "ZONED TIME";
        }
        if (type == ZonedDateTime.class || type == Instant.class) {
            return "ZONED DATETIME";
        }
        if (type == NDuration.class) {
            return "DURATION";
        }
        if (List.class.isAssignableFrom(type) && genericType instanceof ParameterizedType) {
            Type element = ((ParameterizedType) genericType).getActualTypeArguments()[0];
            if (element instanceof Class<?>) {
                return "LIST<" + nebulaTypeFor((Class<?>) element, element) + ">";
            }
        }
        if (Set.class.isAssignableFrom(type) && genericType instanceof ParameterizedType) {
            Type element = ((ParameterizedType) genericType).getActualTypeArguments()[0];
            if (element instanceof Class<?>) {
                return "SET<" + nebulaTypeFor((Class<?>) element, element) + ">";
            }
        }
        if (Map.class.isAssignableFrom(type) && genericType instanceof ParameterizedType) {
            Type[] args = ((ParameterizedType) genericType).getActualTypeArguments();
            if (args.length == 2 && args[0] instanceof Class<?> && args[1] instanceof Class<?>) {
                return "MAP<"
                        + nebulaTypeFor((Class<?>) args[0], args[0])
                        + ", "
                        + nebulaTypeFor((Class<?>) args[1], args[1])
                        + ">";
            }
        }
        return "STRING";
    }
}
