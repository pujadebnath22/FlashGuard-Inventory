package com.flashguard.ordering;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

/** The key is not echoed back, so a leaked key reveals nothing about the original order. */
public class IdempotencyKeyReusedException extends DomainException {

    public IdempotencyKeyReusedException(String idempotencyKey) {
        super(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                "This Idempotency-Key was already used for a different request.",
                detailsOf());
    }
}
