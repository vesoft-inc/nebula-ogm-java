package com.vesoft.nebula.orm.mapping;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class NebulaRow {
    private final Map<String, Object> values;

    public NebulaRow(Map<String, Object> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<String, Object>(values));
    }

    public static NebulaRow of(Map<String, Object> values) {
        return new NebulaRow(values);
    }

    public Map<String, Object> getValues() {
        return values;
    }

    public Object get(String column) {
        return values.get(column);
    }
}

