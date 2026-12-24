package com.vesoft.nebula.orm.mapping;

import com.vesoft.nebula.orm.type.TypeHandler;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Explicit column-to-property mapping definition parsed from XML {@code <resultMap>}, analogous to
 * MyBatis {@code ResultMap}.
 */
public final class ResultMap {
    public static final class ResultMapping {
        private final String column;
        private final String property;
        private final Class<? extends TypeHandler<?>> typeHandlerClass;
        private final boolean id;

        public ResultMapping(
                String column,
                String property,
                Class<? extends TypeHandler<?>> typeHandlerClass,
                boolean id) {
            this.column = Objects.requireNonNull(column, "column");
            this.property = Objects.requireNonNull(property, "property");
            this.typeHandlerClass = typeHandlerClass;
            this.id = id;
        }

        public String getColumn() {
            return column;
        }

        public String getProperty() {
            return property;
        }

        public Class<? extends TypeHandler<?>> getTypeHandlerClass() {
            return typeHandlerClass;
        }

        public boolean isId() {
            return id;
        }
    }

    private final String id;
    private final Class<?> type;
    private final List<ResultMapping> mappings;
    private final Map<String, ResultMapping> byColumn;

    public ResultMap(String id, Class<?> type, List<ResultMapping> mappings) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        this.mappings = Collections.unmodifiableList(new ArrayList<>(mappings));
        Map<String, ResultMapping> index = new LinkedHashMap<>();
        for (ResultMapping mapping : this.mappings) {
            if (index.putIfAbsent(mapping.getColumn(), mapping) != null) {
                throw new IllegalArgumentException(
                        "Duplicate resultMap column mapping: " + mapping.getColumn());
            }
        }
        this.byColumn = Collections.unmodifiableMap(index);
    }

    public String getId() {
        return id;
    }

    public Class<?> getType() {
        return type;
    }

    public List<ResultMapping> getMappings() {
        return mappings;
    }

    public ResultMapping findByColumn(String column) {
        return byColumn.get(column);
    }
}
