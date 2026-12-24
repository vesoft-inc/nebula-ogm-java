package com.vesoft.nebula.orm.session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Immutable page of mapped query results along with total count metadata. */
public final class Page<T> {
    private final List<T> content;
    private final long page;
    private final int size;
    private final long totalElements;

    public Page(List<T> content, long page, int size, long totalElements) {
        Objects.requireNonNull(content, "content");
        if (page < 0) {
            throw new IllegalArgumentException("page must be nonnegative");
        }
        if (size < 1) {
            throw new IllegalArgumentException("size must be positive");
        }
        if (totalElements < 0) {
            throw new IllegalArgumentException("totalElements must be nonnegative");
        }
        this.content = Collections.unmodifiableList(new ArrayList<>(content));
        this.page = page;
        this.size = size;
        this.totalElements = totalElements;
    }

    public List<T> getContent() {
        return content;
    }

    public long getPage() {
        return page;
    }

    public int getSize() {
        return size;
    }

    public long getTotalElements() {
        return totalElements;
    }

    public long getTotalPages() {
        return totalElements == 0 ? 0 : (totalElements + size - 1L) / size;
    }

    public boolean hasNext() {
        return page + 1L < getTotalPages();
    }

    public boolean hasPrevious() {
        return page > 0 && getTotalPages() > 0;
    }

    public boolean isEmpty() {
        return content.isEmpty();
    }
}
