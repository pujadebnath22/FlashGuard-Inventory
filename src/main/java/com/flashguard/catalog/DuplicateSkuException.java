package com.flashguard.catalog;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

public class DuplicateSkuException extends DomainException {

    public DuplicateSkuException(String sku) {
        super(HttpStatus.CONFLICT, "DUPLICATE_SKU",
                "A product with SKU '" + sku + "' already exists.",
                detailsOf("sku", sku));
    }
}
