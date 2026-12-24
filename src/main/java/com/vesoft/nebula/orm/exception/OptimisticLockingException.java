package com.vesoft.nebula.orm.exception;

/** Thrown when a versioned entity update fails due to a concurrent modification conflict. */
public class OptimisticLockingException extends NebulaOgmException {
    private final Class<?> entityType;
    private final Object entityId;
    private final Object expectedVersion;

    public OptimisticLockingException(
            Class<?> entityType, Object entityId, Object expectedVersion) {
        super(
                "Optimistic locking failed for "
                        + entityType.getName()
                        + " [id="
                        + entityId
                        + ", expectedVersion="
                        + expectedVersion
                        + "]");
        this.entityType = entityType;
        this.entityId = entityId;
        this.expectedVersion = expectedVersion;
    }

    public Class<?> getEntityType() {
        return entityType;
    }

    public Object getEntityId() {
        return entityId;
    }

    public Object getExpectedVersion() {
        return expectedVersion;
    }
}
