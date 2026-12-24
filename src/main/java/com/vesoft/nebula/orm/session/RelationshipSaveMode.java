package com.vesoft.nebula.orm.session;

/** Determines how a save treats relationships removed from loaded associations. */
public enum RelationshipSaveMode {
    /** Keep existing edges when objects are removed from an association. */
    PRESERVE,
    /** Delete edges removed from associations loaded by the current session. */
    DELETE_REMOVED
}
