package com.vesoft.nebula.orm.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Maps a node field to a directed edge and its associated entity. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Relationship {
    enum Direction {
        OUTGOING, INCOMING
    }

    /** Graph edge type. May be omitted for fields of a registered relationship entity type. */
    String type() default "";

    Direction direction() default Direction.OUTGOING;
}
