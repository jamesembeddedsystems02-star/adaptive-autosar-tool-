package com.araconfig.core.arxml;

/** Raised when ARXML cannot be read or written. */
public class ArxmlException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ArxmlException(String message) {
        super(message);
    }

    public ArxmlException(String message, Throwable cause) {
        super(message, cause);
    }
}
