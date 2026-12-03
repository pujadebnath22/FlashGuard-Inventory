package com.flashguard.catalog;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

public class InsufficientStockException extends DomainException {

    public InsufficientStockException(Long productId, int requested, int available) {
        super(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK",
                "Requested " + requested + " unit(s) but only " + available + " remain.",
                detailsOf("productId", productId, "requested", requested, "available", available));
    }
}
