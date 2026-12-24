package com.vesoft.nebula.orm.event;

/**
 * Listener for OGM entity lifecycle events, analogous to Neo4j-OGM's {@code EventListener}.
 *
 * <p>All callback methods default to no-ops so callers can override only the hooks they need.
 */
public interface OgmEventListener {
    default void onPreSave(OgmEvent event) {
    }

    default void onPostSave(OgmEvent event) {
    }

    default void onPreDelete(OgmEvent event) {
    }

    default void onPostDelete(OgmEvent event) {
    }
}
