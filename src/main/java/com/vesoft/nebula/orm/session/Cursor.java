package com.vesoft.nebula.orm.session;

import java.util.Iterator;

/**
 * Forward-only streaming result cursor, inspired by MyBatis {@code Cursor} and backed by Nebula
 * Java SDK {@code StreamingResultSet}.
 *
 * <p>Always consume inside a try-with-resources block so underlying streaming resources and pooled
 * clients are released promptly.
 *
 * @param <T> mapped element type
 */
public interface Cursor<T> extends Iterable<T>, AutoCloseable {
    /** Return the current zero-based index of the last consumed element, or -1 before first. */
    int getCurrentIndex();

    /** Return whether the cursor has consumed all elements normally. */
    boolean isConsumed();

    /** Return whether this cursor has been closed. */
    boolean isClosed();

    @Override
    Iterator<T> iterator();

    @Override
    void close();
}
