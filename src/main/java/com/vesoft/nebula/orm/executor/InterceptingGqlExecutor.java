package com.vesoft.nebula.orm.executor;

import com.vesoft.nebula.orm.mapping.NebulaRow;
import com.vesoft.nebula.orm.plugin.GqlInterceptor;
import com.vesoft.nebula.orm.plugin.GqlInvocation;
import com.vesoft.nebula.orm.plugin.GqlInvocation.OperationType;
import com.vesoft.nebula.orm.session.Cursor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Wraps a {@link GqlExecutor} with an ordered chain of {@link GqlInterceptor} plugins.
 */
public final class InterceptingGqlExecutor implements GqlExecutor {
    private final GqlExecutor delegate;
    private final List<GqlInterceptor> interceptors;

    public InterceptingGqlExecutor(GqlExecutor delegate, List<GqlInterceptor> interceptors) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.interceptors =
                interceptors == null
                        ? Collections.emptyList()
                        : Collections.unmodifiableList(new ArrayList<>(interceptors));
    }

    @Override
    public List<NebulaRow> query(String graph, String gql) {
        return query(graph, gql, null);
    }

    @SuppressWarnings("unchecked")
    public List<NebulaRow> query(String graph, String gql, String statementId) {
        if (interceptors.isEmpty()) {
            return delegate.query(graph, gql);
        }
        return (List<NebulaRow>)
                invoke(OperationType.QUERY, graph, gql, statementId, delegate::query);
    }

    @Override
    public int update(String graph, String gql) {
        return update(graph, gql, null);
    }

    public int update(String graph, String gql, String statementId) {
        if (interceptors.isEmpty()) {
            return delegate.update(graph, gql);
        }
        Object result = invoke(OperationType.UPDATE, graph, gql, statementId, delegate::update);
        return ((Number) result).intValue();
    }

    @Override
    public Cursor<NebulaRow> stream(String graph, String gql) {
        return stream(graph, gql, null);
    }

    @SuppressWarnings("unchecked")
    public Cursor<NebulaRow> stream(String graph, String gql, String statementId) {
        if (interceptors.isEmpty()) {
            return delegate.stream(graph, gql);
        }
        return (Cursor<NebulaRow>)
                invoke(OperationType.STREAM, graph, gql, statementId, delegate::stream);
    }

    private Object invoke(
            OperationType operationType,
            String graph,
            String gql,
            String statementId,
            GqlInvocation.ExecutorAction terminal) {
        return chain(operationType, statementId, 0, terminal).execute(graph, gql);
    }

    private GqlInvocation.ExecutorAction chain(
            OperationType operationType,
            String statementId,
            int index,
            GqlInvocation.ExecutorAction terminal) {
        if (index >= interceptors.size()) {
            return terminal;
        }
        GqlInterceptor current = interceptors.get(index);
        GqlInvocation.ExecutorAction next =
                chain(operationType, statementId, index + 1, terminal);
        return (graph, gql) ->
                current.intercept(
                        new GqlInvocation(operationType, graph, gql, statementId, next));
    }
}
