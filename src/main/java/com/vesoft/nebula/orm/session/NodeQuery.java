package com.vesoft.nebula.orm.session;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Filters, ordering and optional pagination for a query of mapped nodes. */
public final class NodeQuery {
    static final NodeQuery ALL = builder().build();

    public enum Direction {
        ASC,
        DESC
    }

    public enum Comparison {
        EQ("="),
        NE("<>"),
        GT(">"),
        GTE(">="),
        LT("<"),
        LTE("<=");

        final String operator;

        Comparison(String operator) {
            this.operator = operator;
        }
    }

    final Filter filter;
    final List<Order> orders;
    final long pageIndex;
    final long offset;
    final int pageSize;

    private NodeQuery(Builder builder) {
        filter = builder.filter;
        orders = Collections.unmodifiableList(new ArrayList<>(builder.orders));
        pageIndex = builder.pageIndex;
        offset = builder.offset;
        pageSize = builder.pageSize;
    }

    public static Builder builder() {
        return new Builder();
    }

    public long getPageIndex() {
        return pageIndex;
    }

    public long getOffset() {
        return offset;
    }

    public int getPageSize() {
        return pageSize;
    }

    public static final class Builder {
        private Filter filter;
        private final List<Order> orders = new ArrayList<>();
        private long pageIndex;
        private long offset;
        private int pageSize;

        /** Set the predicate. Use Filter.and or Filter.or to combine predicates. */
        public Builder where(Filter filter) {
            this.filter = Objects.requireNonNull(filter, "filter");
            return this;
        }

        /** Append a sort key. Earlier keys take precedence. */
        public Builder orderBy(String property, Direction direction) {
            orders.add(new Order(property, direction));
            return this;
        }

        /** Select a page by zero-based index and positive size. */
        public Builder page(long index, int size) {
            if (index < 0 || size < 1) {
                throw new IllegalArgumentException(
                        "Page index must be nonnegative and size must be positive");
            }
            try {
                offset = Math.multiplyExact(index, (long) size);
            } catch (ArithmeticException e) {
                throw new IllegalArgumentException("Page offset is too large", e);
            }
            pageIndex = index;
            pageSize = size;
            return this;
        }

        public NodeQuery build() {
            return new NodeQuery(this);
        }
    }

    /** A comparison on a mapped property, or a group of comparisons. */
    public static final class Filter {
        enum Kind {
            COMPARISON,
            LIKE,
            STARTS_WITH,
            ENDS_WITH,
            CONTAINS,
            BETWEEN,
            IN,
            IS_NULL,
            IS_NOT_NULL,
            AND,
            OR,
            NOT
        }

        final Kind kind;
        final String property;
        final Comparison comparison;
        final Object value;
        final List<?> children;

        private Filter(
                Kind kind,
                String property,
                Comparison comparison,
                Object value,
                List<?> children) {
            this.kind = kind;
            this.property = property;
            this.comparison = comparison;
            this.value = value;
            this.children = children;
        }

        public static Filter compare(String property, Comparison comparison, Object value) {
            Objects.requireNonNull(comparison, "comparison");
            if (value == null) {
                if (comparison == Comparison.EQ) {
                    return isNull(property);
                }
                if (comparison == Comparison.NE) {
                    return isNotNull(property);
                }
                throw new IllegalArgumentException("Null is valid only for EQ and NE comparisons");
            }
            return new Filter(
                    Kind.COMPARISON,
                    requireProperty(property),
                    comparison,
                    value,
                    Collections.emptyList());
        }

        public static Filter eq(String property, Object value) {
            return compare(property, Comparison.EQ, value);
        }

        public static Filter ne(String property, Object value) {
            return compare(property, Comparison.NE, value);
        }

        public static Filter gt(String property, Object value) {
            return compare(property, Comparison.GT, value);
        }

        public static Filter gte(String property, Object value) {
            return compare(property, Comparison.GTE, value);
        }

        public static Filter lt(String property, Object value) {
            return compare(property, Comparison.LT, value);
        }

        public static Filter lte(String property, Object value) {
            return compare(property, Comparison.LTE, value);
        }

        /** Match a GQL LIKE pattern. Percent and underscore are wildcards. */
        public static Filter like(String property, String pattern) {
            return new Filter(
                    Kind.LIKE,
                    requireProperty(property),
                    null,
                    Objects.requireNonNull(pattern, "pattern"),
                    Collections.emptyList());
        }

        /** Match string properties starting with the given prefix. */
        public static Filter startsWith(String property, String prefix) {
            return new Filter(
                    Kind.STARTS_WITH,
                    requireProperty(property),
                    null,
                    Objects.requireNonNull(prefix, "prefix"),
                    Collections.emptyList());
        }

        /** Match string properties ending with the given suffix. */
        public static Filter endsWith(String property, String suffix) {
            return new Filter(
                    Kind.ENDS_WITH,
                    requireProperty(property),
                    null,
                    Objects.requireNonNull(suffix, "suffix"),
                    Collections.emptyList());
        }

        /** Match string properties containing the given substring. */
        public static Filter contains(String property, String substring) {
            return new Filter(
                    Kind.CONTAINS,
                    requireProperty(property),
                    null,
                    Objects.requireNonNull(substring, "substring"),
                    Collections.emptyList());
        }

        /**
         * Match property values inclusively between {@code low} and {@code high}.
         */
        public static Filter between(String property, Object low, Object high) {
            Objects.requireNonNull(low, "low");
            Objects.requireNonNull(high, "high");
            return new Filter(
                    Kind.BETWEEN,
                    requireProperty(property),
                    null,
                    null,
                    Collections.unmodifiableList(Arrays.asList(low, high)));
        }

        /** Match one of the supplied non-null values. An empty collection matches nothing. */
        public static Filter in(String property, Collection<?> values) {
            List<Object> copy = new ArrayList<>(Objects.requireNonNull(values, "values"));
            for (Object value : copy) {
                Objects.requireNonNull(value, "IN value");
            }
            return new Filter(
                    Kind.IN,
                    requireProperty(property),
                    null,
                    null,
                    Collections.unmodifiableList(copy));
        }

        public static Filter isNull(String property) {
            return new Filter(
                    Kind.IS_NULL, requireProperty(property), null, null, Collections.emptyList());
        }

        public static Filter isNotNull(String property) {
            return new Filter(
                    Kind.IS_NOT_NULL,
                    requireProperty(property),
                    null,
                    null,
                    Collections.emptyList());
        }

        public static Filter and(Filter... filters) {
            return group(Kind.AND, filters);
        }

        public static Filter or(Filter... filters) {
            return group(Kind.OR, filters);
        }

        public static Filter not(Filter filter) {
            Objects.requireNonNull(filter, "filter");
            return new Filter(
                    Kind.NOT, null, null, null, Collections.singletonList(filter));
        }

        private static Filter group(Kind kind, Filter[] filters) {
            List<Filter> entries = Arrays.asList(filters.clone());
            if (entries.isEmpty() || entries.contains(null)) {
                throw new IllegalArgumentException("A filter group requires non-null filters");
            }
            return new Filter(kind, null, null, null, Collections.unmodifiableList(entries));
        }
    }

    static final class Order {
        final String property;
        final Direction direction;

        private Order(String property, Direction direction) {
            this.property = requireProperty(property);
            this.direction = Objects.requireNonNull(direction, "direction");
        }
    }

    private static String requireProperty(String property) {
        if (property == null || property.trim().isEmpty()) {
            throw new IllegalArgumentException("A mapped property name is required");
        }
        return property;
    }
}
