package com.flashguard.ordering;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

public class QuantityLimitExceededException extends DomainException {

    public QuantityLimitExceededException(int requested, int maxQuantityPerOrder) {
        super(HttpStatus.BAD_REQUEST, "QUANTITY_LIMIT_EXCEEDED",
                "At most " + maxQuantityPerOrder + " unit(s) can be bought per order.",
                detailsOf("requested", requested, "maxQuantityPerOrder", maxQuantityPerOrder));
    }
}
