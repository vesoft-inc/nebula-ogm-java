package com.vesoft.nebula.orm.exception;

import com.vesoft.nebula.driver.graph.ErrorCode;

/**
 * Thrown when NebulaGraph rejects or fails to execute a GQL statement.
 *
 * <p>Extends {@link IllegalStateException} for backward compatibility with callers catching the
 * original executor exception type.
 */
public class GqlExecutionException extends IllegalStateException {
    private final ErrorCode errorCode;
    private final String errorMessage;
    private final String gql;

    public GqlExecutionException(
            String message, ErrorCode errorCode, String errorMessage, String gql) {
        super(message);
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.gql = gql;
    }

    public GqlExecutionException(String message, String gql, Throwable cause) {
        super(message, cause);
        this.errorCode = null;
        this.errorMessage = cause == null ? null : cause.getMessage();
        this.gql = gql;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getGql() {
        return gql;
    }
}
