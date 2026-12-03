package com.flashguard.catalog;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

/** A restock would push the stock counter past its maximum ({@link Integer#MAX_VALUE}). Nothing is changed. */
public class StockLimitExceededException extends DomainException {

    public StockLimitExceededException(Long productId, int currentStock, int requested) {
        super(HttpStatus.CONFLICT, "STOCK_LIMIT_EXCEEDED",
                "Adding " + requested + " unit(s) would exceed the maximum stock of " + Integer.MAX_VALUE + ".",
                detailsOf("productId", productId, "currentStock", currentStock, "requested", requested,
                        "maximumStock", Integer.MAX_VALUE));
    }
}
