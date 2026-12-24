package com.vesoft.nebula.orm.plugin;

import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Built-in {@link GqlInterceptor} that logs executed GQL statements, timings, and slow queries.
 */
public final class LoggingGqlInterceptor implements GqlInterceptor {
    private static final Logger LOGGER = LoggerFactory.getLogger(LoggingGqlInterceptor.class);

    private final long slowQueryThresholdMs;

    /** Create an interceptor that logs all GQL at DEBUG level without slow-query warnings. */
    public LoggingGqlInterceptor() {
        this(-1L);
    }

    /**
     * Create an interceptor that logs slow queries exceeding {@code slowQueryThresholdMs} at WARN
     * level.
     */
    public LoggingGqlInterceptor(long slowQueryThresholdMs) {
        this.slowQueryThresholdMs = slowQueryThresholdMs;
    }

    @Override
    public Object intercept(GqlInvocation invocation) {
        long startNanos = System.nanoTime();
        try {
            Object result = invocation.proceed();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            if (slowQueryThresholdMs >= 0 && elapsedMs >= slowQueryThresholdMs) {
                LOGGER.warn(
                        "Slow GQL [{} ms] ({}) graph={} statement={}: {}",
                        elapsedMs,
                        invocation.getOperationType(),
                        invocation.getGraph(),
                        invocation.getStatementId(),
                        invocation.getGql());
            } else if (LOGGER.isDebugEnabled()) {
                LOGGER.debug(
                        "Executed GQL [{} ms] ({}) graph={} statement={}: {}",
                        elapsedMs,
                        invocation.getOperationType(),
                        invocation.getGraph(),
                        invocation.getStatementId(),
                        invocation.getGql());
            }
            return result;
        } catch (RuntimeException e) {
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            LOGGER.warn(
                    "Failed GQL [{} ms] ({}) graph={} statement={}: {} -> {}",
                    elapsedMs,
                    invocation.getOperationType(),
                    invocation.getGraph(),
                    invocation.getStatementId(),
                    invocation.getGql(),
                    e.getMessage());
            throw e;
        }
    }
}
