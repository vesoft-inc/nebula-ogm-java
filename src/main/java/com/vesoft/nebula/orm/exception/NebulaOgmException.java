package com.vesoft.nebula.orm.exception;

/** Base runtime exception for NebulaGraph OGM errors. */
public class NebulaOgmException extends RuntimeException {
    public NebulaOgmException(String message) {
        super(message);
    }

    public NebulaOgmException(String message, Throwable cause) {
        super(message, cause);
    }
}
