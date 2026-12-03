package com.flashguard.catalog;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

public class ProductNotFoundException extends DomainException {

    public ProductNotFoundException(Long productId) {
        super(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND",
                "Product " + productId + " does not exist.",
                detailsOf("productId", productId));
    }
}
