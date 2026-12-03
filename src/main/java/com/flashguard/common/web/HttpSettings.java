package com.flashguard.common.web;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * {@code flashguard.http.*}. The body limit protects the JSON endpoints from oversized payloads; it
 * is not a substitute for rate limiting, which belongs in front of the service (gateway or proxy).
 */
@ConfigurationProperties("flashguard.http")
public record HttpSettings(@DefaultValue("16KB") DataSize maxRequestBodySize) {

    public HttpSettings {
        if (maxRequestBodySize.toBytes() <= 0) {
            throw new IllegalArgumentException("flashguard.http.max-request-body-size must be positive");
        }
    }
}
