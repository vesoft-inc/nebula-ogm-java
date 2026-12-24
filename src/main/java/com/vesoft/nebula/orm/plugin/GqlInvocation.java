package com.vesoft.nebula.orm.plugin;

import java.util.Objects;

/**
 * Represents a single GQL execution passing through the {@link GqlInterceptor} chain, analogous to
 * MyBatis {@code Invocation}.
 */
public final class GqlInvocation {
    public enum OperationType {
        QUERY,
        UPDATE,
        STREAM
    }

    @FunctionalInterface
    public interface ExecutorAction {
        Object execute(String graph, String gql);
    }

    private final OperationType operationType;
    private final String statementId;
    private String graph;
    private String gql;
    private final ExecutorAction next;

    public GqlInvocation(
            OperationType operationType,
            String graph,
            String gql,
            String statementId,
            ExecutorAction next) {
        this.operationType = Objects.requireNonNull(operationType, "operationType");
        this.graph = graph;
        this.gql = gql;
        this.statementId = statementId;
        this.next = Objects.requireNonNull(next, "next");
    }

    public OperationType getOperationType() {
        return operationType;
    }

    public String getGraph() {
        return graph;
    }

    public void setGraph(String graph) {
        this.graph = graph;
    }

    public String getGql() {
        return gql;
    }

    public void setGql(String gql) {
        this.gql = gql;
    }

    /**
     * Optional mapper statement ID, or {@code null} for OGM entity and ad-hoc operations.
     */
    public String getStatementId() {
        return statementId;
    }

    /**
     * Invoke the next interceptor in the chain or the underlying {@code GqlExecutor}.
     */
    public Object proceed() {
        return next.execute(graph, gql);
    }
}
