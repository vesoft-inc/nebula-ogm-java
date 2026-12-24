package com.vesoft.nebula.orm.id;

import java.util.UUID;

/**
 * Generates random UUID strings for string {@code @Id} fields.
 */
public class UuidStrategy implements IdStrategy {
    @Override
    public String generateId(Object entity) {
        return UUID.randomUUID().toString();
    }
}
