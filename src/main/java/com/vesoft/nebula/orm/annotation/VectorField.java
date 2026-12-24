package com.vesoft.nebula.orm.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares the fixed vector dimension for a NebulaGraph {@code VECTOR<dim, FLOAT>} field.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface VectorField {
    int dim();
}
