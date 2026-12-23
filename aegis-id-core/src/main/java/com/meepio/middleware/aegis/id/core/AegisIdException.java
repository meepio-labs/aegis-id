package com.meepio.middleware.aegis.id.core;

/** Aegis ID 统一异常。 */
public class AegisIdException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public AegisIdException(String message) {
        super(message);
    }

    public AegisIdException(String message, Throwable cause) {
        super(message, cause);
    }
}