package com.flashguard.catalog;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

public class ProductUnavailableException extends DomainException {

    public ProductUnavailableException(Long productId) {
        super(HttpStatus.CONFLICT, "PRODUCT_UNAVAILABLE",
                "Product " + productId + " is not available for sale.",
                detailsOf("productId", productId));
    }
}
