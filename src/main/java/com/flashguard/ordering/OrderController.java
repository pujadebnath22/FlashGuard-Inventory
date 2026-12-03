package com.flashguard.ordering;

import com.flashguard.ordering.api.OrderView;
import com.flashguard.ordering.api.PurchaseRequest;
import com.flashguard.ordering.api.SalesSummaryView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OrderController {

    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    static final String REPLAYED_HEADER = "Idempotent-Replayed";

    private final PurchaseService purchases;
    private final OrderQueryService queries;

    public OrderController(PurchaseService purchases, OrderQueryService queries) {
        this.purchases = purchases;
        this.queries = queries;
    }

    /**
     * Places an order. Returns {@code 201} for a new order, or {@code 200} with
     * {@code Idempotent-Replayed: true} when the same {@code Idempotency-Key} was already used for an
     * identical request.
     */
    @PostMapping("/api/orders")
    public ResponseEntity<OrderView> place(
            @Valid @RequestBody PurchaseRequest request,
            @RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false)
            @Size(min = 8, max = 80) @Pattern(regexp = "[A-Za-z0-9._:-]+") String idempotencyKey) {
        PurchaseOutcome outcome = purchases.purchase(new PurchaseCommand(request.productId(), request.customerId(),
                request.quantity(), idempotencyKey));
        if (outcome.replayed()) {
            return ResponseEntity.ok().header(REPLAYED_HEADER, "true").body(outcome.order());
        }
        return ResponseEntity.created(URI.create("/api/orders/" + outcome.order().id())).body(outcome.order());
    }

    @GetMapping("/api/orders/{orderId}")
    public OrderView get(@PathVariable long orderId) {
        return queries.get(orderId);
    }

    @GetMapping("/api/products/{productId}/sales")
    public SalesSummaryView sales(@PathVariable long productId) {
        return queries.salesSummary(productId);
    }
}
