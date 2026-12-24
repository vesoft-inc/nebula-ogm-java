package com.vesoft.nebula.orm.annotation;

import com.vesoft.nebula.orm.id.IdStrategy;
import com.vesoft.nebula.orm.id.UuidStrategy;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Configures automatic ID generation for an {@link Id} field when its value is unset.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface GeneratedValue {
    /**
     * The {@link IdStrategy} implementation used to produce IDs.
     */
    Class<? extends IdStrategy> strategy() default UuidStrategy.class;
}
