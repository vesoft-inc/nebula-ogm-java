package com.vesoft.nebula.orm.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a numeric property on a node entity for optimistic locking.
 *
 * <p>On initial insert, a {@code null} version is initialized to {@code 0}. On subsequent saves,
 * the update requires the stored version to match the entity's current version and increments it by
 * one, throwing {@link com.vesoft.nebula.orm.exception.OptimisticLockingException} on conflict.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Version {
}
