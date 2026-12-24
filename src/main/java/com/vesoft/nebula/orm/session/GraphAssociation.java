package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.annotation.Relationship;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class GraphAssociation {
    private final Field field;
    private final boolean collection;
    private final boolean set;
    private final Class<?> valueType;
    final boolean outgoing;
    private final String declaredName;
    GraphEntityMapping target;
    GraphEntityMapping edge;
    String name;

    GraphAssociation(Field field, Relationship annotation) {
        this.field = field;
        Class<?> fieldType = field.getType();
        collection = Collection.class.isAssignableFrom(fieldType);
        set = Set.class.isAssignableFrom(fieldType);
        outgoing = annotation.direction() == Relationship.Direction.OUTGOING;
        declaredName =
                annotation.type().isEmpty()
                        ? null
                        : GraphEntityMapping.identifier(annotation.type());
        if (collection) {
            Type generic = field.getGenericType();
            if (!(generic instanceof ParameterizedType)
                || !fieldType.isAssignableFrom(set ? LinkedHashSet.class : ArrayList.class)) {
                throw invalid("Expected a supported collection with a concrete entity type");
            }
            Type elementType = ((ParameterizedType) generic).getActualTypeArguments()[0];
            if (!(elementType instanceof Class<?>)) {
                throw invalid("Expected a concrete entity type as collection element");
            }
            valueType = (Class<?>) elementType;
        } else {
            valueType = fieldType;
        }
    }

    void bind(GraphEntityMapping owner, Map<Class<?>, GraphEntityMapping> mappings) {
        GraphEntityMapping value = mappings.get(valueType);
        if (value == null) {
            throw invalid("Unregistered associated entity type " + valueType.getName());
        }
        if (!value.relationship) {
            if (declaredName == null) {
                throw invalid("An edge type is required for a node association");
            }
            name = declaredName;
            target = value;
            return;
        }
        if ((outgoing ? value.startType() : value.endType()) != owner.type) {
            throw invalid("The owning node does not match the directed edge endpoint");
        }
        if (declaredName != null && !declaredName.equals(value.name)) {
            throw invalid("Edge type differs from the declared relationship entity type");
        }
        name = value.name;
        edge = value;
        target = mappings.get(outgoing ? value.endType() : value.startType());
    }

    Collection<?> values(Object owner) {
        try {
            Object value = field.get(owner);
            if (value == null) {
                return Collections.emptyList();
            }
            return collection ? (Collection<?>) value : Collections.singletonList(value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read association " + field, e);
        }
    }

    void clear(Object owner) {
        assign(owner, Collections.emptyList());
    }

    void assign(Object owner, List<Object> values) {
        if (!collection && values.size() > 1) {
            throw new IllegalStateException(
                    "Multiple relationships for single-valued field " + field);
        }
        try {
            if (collection) {
                field.set(owner, set ? new LinkedHashSet<>(values) : new ArrayList<>(values));
            } else {
                field.set(owner, values.isEmpty() ? null : values.get(0));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot populate association " + field, e);
        }
    }

    IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(field + ": " + message);
    }
}
