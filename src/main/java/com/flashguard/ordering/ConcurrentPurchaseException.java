package com.flashguard.ordering;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

/** Optimistic-lock conflicts persisted for every configured attempt. */
public class ConcurrentPurchaseException extends DomainException {

    public ConcurrentPurchaseException(long productId, int attempts) {
        super(HttpStatus.CONFLICT, "CONCURRENT_PURCHASE_CONFLICT",
                "Stock for product " + productId + " kept changing; gave up after " + attempts
                        + " attempt(s). Retry the request.",
                detailsOf("productId", productId, "attempts", attempts));
    }
}
