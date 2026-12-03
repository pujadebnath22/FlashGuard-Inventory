package com.flashguard.common.error;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * A business-rule violation that maps to a specific HTTP status and a stable, machine-readable
 * {@code code}. {@link ApiExceptionHandler} turns every subclass into an RFC 9457 problem response.
 */
public abstract class DomainException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Map<String, Object> details;

    /**
     * @param details properties exposed in the problem response (e.g. the available stock); build
     *     them with {@link #detailsOf(Object...)}
     */
    protected DomainException(HttpStatus status, String code, String message, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    /** Builds an ordered detail map from name/value pairs; values may be null. */
    protected static Map<String, Object> detailsOf(Object... namesAndValues) {
        if (namesAndValues.length % 2 != 0) {
            throw new IllegalArgumentException("details must be name/value pairs");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            map.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return map;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }
}
