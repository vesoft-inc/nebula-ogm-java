package com.vesoft.nebula.orm.event;

import java.util.Objects;

/** Lifecycle event emitted during entity persistence and deletion. */
public final class OgmEvent {
    public enum Type {
        PRE_SAVE,
        POST_SAVE,
        PRE_DELETE,
        POST_DELETE
    }

    private final Type type;
    private final Object entity;

    public OgmEvent(Type type, Object entity) {
        this.type = Objects.requireNonNull(type, "type");
        this.entity = Objects.requireNonNull(entity, "entity");
    }

    public Type getType() {
        return type;
    }

    public Object getEntity() {
        return entity;
    }
}
