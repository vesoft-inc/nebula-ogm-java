package com.vesoft.nebula.orm.id;

/**
 * Strategy for automatically generating primary key values for {@code @Id @GeneratedValue} fields.
 */
public interface IdStrategy {
    /**
     * Generate a non-null identifier for the given entity before persisting it.
     *
     * @param entity the entity being saved
     * @return the generated identifier value
     */
    Object generateId(Object entity);
}
