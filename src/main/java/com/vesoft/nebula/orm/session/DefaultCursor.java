package com.vesoft.nebula.orm.session;

import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Default forward-only {@link Cursor} implementation with guaranteed cleanup on close or EOF.
 */
public final class DefaultCursor<T> implements Cursor<T> {
    private final Iterator<T> delegate;
    private final Runnable onClose;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private boolean iteratorOpened;
    private boolean consumed;
    private int currentIndex = -1;

    public DefaultCursor(Iterator<T> delegate, Runnable onClose) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.onClose = onClose;
    }

    /** Wrap an existing cursor and transform each element lazily. */
    public static <S, R> Cursor<R> map(Cursor<S> source, Function<S, R> mapper) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(mapper, "mapper");
        Iterator<S> raw = source.iterator();
        Iterator<R> transformed = new MappingIterator<>(raw, mapper);
        return new DefaultCursor<>(transformed, source::close);
    }

    private static final class MappingIterator<S, R> implements Iterator<R> {
        private final Iterator<S> raw;
        private final Function<S, R> mapper;

        MappingIterator(Iterator<S> raw, Function<S, R> mapper) {
            this.raw = raw;
            this.mapper = mapper;
        }

        @Override
        public boolean hasNext() {
            return raw.hasNext();
        }

        @Override
        public R next() {
            return mapper.apply(raw.next());
        }
    }

    @Override
    public int getCurrentIndex() {
        return currentIndex;
    }

    @Override
    public boolean isConsumed() {
        return consumed;
    }

    @Override
    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public Iterator<T> iterator() {
        if (iteratorOpened) {
            throw new IllegalStateException("Cursor can only be iterated once");
        }
        iteratorOpened = true;
        return new Iterator<T>() {
            @Override
            public boolean hasNext() {
                if (closed.get()) {
                    return false;
                }
                boolean more = delegate.hasNext();
                if (!more) {
                    consumed = true;
                    close();
                }
                return more;
            }

            @Override
            public T next() {
                if (closed.get() || !hasNext()) {
                    throw new NoSuchElementException("No more elements in cursor");
                }
                T value = delegate.next();
                currentIndex++;
                return value;
            }
        };
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true) && onClose != null) {
            onClose.run();
        }
    }
}
