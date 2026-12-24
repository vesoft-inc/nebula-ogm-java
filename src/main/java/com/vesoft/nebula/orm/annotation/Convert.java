package com.vesoft.nebula.orm.annotation;

import com.vesoft.nebula.orm.type.TypeHandler;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Specifies a custom {@link TypeHandler} for converting an entity field to and from NebulaGraph
 * values.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Convert {
    Class<? extends TypeHandler<?>> value();
}
