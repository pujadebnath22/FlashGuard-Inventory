package com.flashguard.ordering;

import com.flashguard.common.error.DomainException;
import org.springframework.http.HttpStatus;

public class OrderNotFoundException extends DomainException {

    public OrderNotFoundException(long orderId) {
        super(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND",
                "Order " + orderId + " does not exist.",
                detailsOf("orderId", orderId));
    }
}
