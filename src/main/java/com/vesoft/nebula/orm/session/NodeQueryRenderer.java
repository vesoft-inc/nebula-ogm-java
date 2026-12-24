package com.vesoft.nebula.orm.session;

import com.vesoft.nebula.orm.session.NodeQuery.Filter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

final class NodeQueryRenderer {
    private final GraphEntityMapping mapping;
    private final Map<String, Object> values;

    NodeQueryRenderer(GraphEntityMapping mapping, Map<String, Object> values) {
        this.mapping = mapping;
        this.values = values;
    }

    String render(NodeQuery query) {
        StringBuilder gql = new StringBuilder("MATCH (n@").append(mapping.name).append(')');
        if (query.filter != null) {
            gql.append(" WHERE ").append(predicate(query.filter));
        }
        StringJoiner projection = new StringJoiner(", ");
        mapping.project("n", projection);
        gql.append(" RETURN ").append(projection);

        Map<String, NodeQuery.Direction> order = new LinkedHashMap<>();
        for (NodeQuery.Order item : query.orders) {
            String alias = mapping.queryProjectionAlias(item.property);
            if (order.putIfAbsent(alias, item.direction) != null) {
                throw new IllegalArgumentException("Duplicate sort property " + item.property);
            }
        }
        if (query.pageSize > 0) {
            order.putIfAbsent(mapping.idProjectionAlias(), NodeQuery.Direction.ASC);
        }
        if (!order.isEmpty()) {
            StringJoiner terms = new StringJoiner(", ");
            order.forEach((alias, direction) -> terms.add(alias + " " + direction));
            gql.append(" ORDER BY ").append(terms);
        }
        if (query.pageSize > 0) {
            gql.append(" OFFSET ")
                    .append(parameter(query.offset))
                    .append(" LIMIT ")
                    .append(parameter(query.pageSize));
        }
        return gql.toString();
    }

    String renderCount(NodeQuery query) {
        StringBuilder gql = new StringBuilder("MATCH (n@").append(mapping.name).append(')');
        if (query != null && query.filter != null) {
            gql.append(" WHERE ").append(predicate(query.filter));
        }
        return gql.append(" RETURN count(n) AS total").toString();
    }

    String renderDelete(NodeQuery query, boolean detach) {
        StringBuilder gql = new StringBuilder("MATCH (n@").append(mapping.name).append(')');
        if (query != null && query.filter != null) {
            gql.append(" WHERE ").append(predicate(query.filter));
        }
        return gql.append(detach ? " DETACH DELETE n" : " DELETE n").toString();
    }

    private String predicate(Filter filter) {
        if (filter.kind == Filter.Kind.AND || filter.kind == Filter.Kind.OR) {
            StringJoiner group = new StringJoiner(" " + filter.kind + " ", "(", ")");
            for (Object child : filter.children) {
                group.add(predicate((Filter) child));
            }
            return group.toString();
        }
        if (filter.kind == Filter.Kind.NOT) {
            return "NOT (" + predicate((Filter) filter.children.get(0)) + ")";
        }
        String graphProp = mapping.queryProperty(filter.property);
        String property = "n." + graphProp;
        switch (filter.kind) {
            case COMPARISON:
                return property
                        + " "
                        + filter.comparison.operator
                        + " "
                        + valueExpression(graphProp, filter.value);
            case LIKE:
                return property + " LIKE " + parameter(filter.value);
            case STARTS_WITH:
                return property
                        + " LIKE "
                        + parameter(escapeLikeLiteral((String) filter.value) + "%");
            case ENDS_WITH:
                return property
                        + " LIKE "
                        + parameter("%" + escapeLikeLiteral((String) filter.value));
            case CONTAINS:
                return "contains(" + property + ", " + parameter(filter.value) + ")";
            case BETWEEN:
                return "("
                        + property
                        + " >= "
                        + valueExpression(graphProp, filter.children.get(0))
                        + " AND "
                        + property
                        + " <= "
                        + valueExpression(graphProp, filter.children.get(1))
                        + ")";
            case IN:
                if (filter.children.isEmpty()) {
                    return "FALSE";
                }
                StringJoiner candidates = new StringJoiner(", ", "[", "]");
                filter.children.forEach(
                    value -> candidates.add(valueExpression(graphProp, value)));
                return property + " IN " + candidates;
            case IS_NULL:
                return property + " IS NULL";
            case IS_NOT_NULL:
                return property + " IS NOT NULL";
            default:
                throw new IllegalStateException("Unknown filter kind " + filter.kind);
        }
    }

    private String valueExpression(String graphProp, Object value) {
        if (mapping.hasFieldHandler(graphProp)) {
            return mapping.formatPropertyValue(graphProp, value);
        }
        return parameter(value);
    }

    private static String escapeLikeLiteral(String literal) {
        StringBuilder escaped = new StringBuilder(literal.length());
        for (int i = 0; i < literal.length(); i++) {
            char ch = literal.charAt(i);
            if (ch == '\\' || ch == '%' || ch == '_') {
                escaped.append('\\');
            }
            escaped.append(ch);
        }
        return escaped.toString();
    }

    private String parameter(Object value) {
        String name = "p" + values.size();
        values.put(name, value);
        return "#{" + name + "}";
    }
}
