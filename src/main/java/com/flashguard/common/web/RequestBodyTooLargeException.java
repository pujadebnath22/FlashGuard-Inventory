package com.flashguard.common.web;

import java.io.IOException;

/**
 * Raised while reading a request body that has no declared length once it exceeds the limit. It is
 * an {@link IOException} so that it surfaces through Spring's message converters, and
 * {@code ApiExceptionHandler} maps it to {@code 413 PAYLOAD_TOO_LARGE}.
 */
public class RequestBodyTooLargeException extends IOException {

    private final long maxBytes;

    public RequestBodyTooLargeException(long maxBytes) {
        super("Request body exceeds " + maxBytes + " bytes");
        this.maxBytes = maxBytes;
    }

    public long maxBytes() {
        return maxBytes;
    }
}
