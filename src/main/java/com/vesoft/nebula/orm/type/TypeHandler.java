package com.vesoft.nebula.orm.type;

/**
 * Bidirectional converter between a Java type and NebulaGraph GQL literals / driver values.
 *
 * <p>Combines the roles of MyBatis {@code TypeHandler} and Neo4j-OGM {@code AttributeConverter}.
 *
 * @param <T> Java property or parameter type
 */
public interface TypeHandler<T> {
    /**
     * Render a non-null Java value as a NebulaGraph GQL literal expression.
     *
     * @param value non-null Java value
     * @return valid NebulaGraph GQL literal
     */
    String toGqlLiteral(T value);

    /**
     * Convert a non-null value returned by the NebulaGraph driver into the target Java type.
     *
     * @param rawValue raw value extracted from a Nebula {@code ResultSet}
     * @param targetType expected Java type
     * @return converted Java value
     */
    T fromNebulaValue(Object rawValue, Class<? extends T> targetType);
}
