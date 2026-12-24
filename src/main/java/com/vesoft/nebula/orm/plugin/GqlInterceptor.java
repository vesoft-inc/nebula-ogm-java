package com.vesoft.nebula.orm.plugin;

/**
 * MyBatis-style plugin interceptor that wraps every GQL query, update, and streaming call.
 *
 * <p>Typical uses include SQL/GQL logging, slow-query auditing, metrics collection, multi-tenant
 * graph routing, or statement rewriting.
 */
@FunctionalInterface
public interface GqlInterceptor {
    Object intercept(GqlInvocation invocation);
}
