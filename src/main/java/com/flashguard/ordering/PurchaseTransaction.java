package com.flashguard.ordering;

import com.flashguard.catalog.Product;
import com.flashguard.catalog.ProductNotFoundException;
import com.flashguard.catalog.ProductRepository;
import com.flashguard.ordering.api.OrderView;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * One purchase attempt as a single database transaction: check, decrement and record, or nothing.
 *
 * <p>Write order matters. The version-checked stock UPDATE is flushed before the order INSERT, so a
 * lost race fails fast (before any order row exists), and the foreign-key check on
 * {@code purchase_order.product_id} runs against a product row this transaction already holds
 * exclusively, which avoids the shared-then-exclusive lock upgrade that could deadlock two buyers.
 */
@Component
public class PurchaseTransaction {

    private final TransactionTemplate transactions;
    private final ProductRepository products;
    private final PurchaseOrderRepository orders;
    private final Clock clock;

    public PurchaseTransaction(PlatformTransactionManager transactionManager, ProductRepository products,
            PurchaseOrderRepository orders, Clock clock) {
        this.transactions = new TransactionTemplate(transactionManager);
        this.products = products;
        this.orders = orders;
        this.clock = clock;
    }

    /**
     * Runs one attempt. Any exception rolls the whole attempt back, including
     * {@code ObjectOptimisticLockingFailureException} when another purchase committed first.
     */
    public PurchaseOutcome execute(PurchaseCommand command) {
        return Objects.requireNonNull(transactions.execute(status -> attempt(command)));
    }

    private PurchaseOutcome attempt(PurchaseCommand command) {
        if (command.idempotencyKey() != null) {
            Optional<PurchaseOrder> previous = orders.findByCustomerIdAndIdempotencyKey(command.customerId(), command.idempotencyKey());
            if (previous.isPresent()) {
                return replay(previous.get(), command);
            }
        }
        Product product = products.findById(command.productId())
                .orElseThrow(() -> new ProductNotFoundException(command.productId()));
        Instant now = clock.instant();
        product.withdraw(command.quantity(), now);
        products.saveAndFlush(product);
        PurchaseOrder order = orders.saveAndFlush(new PurchaseOrder(command.productId(), command.customerId(),
                command.quantity(), command.idempotencyKey(), now));
        return new PurchaseOutcome(OrderView.of(order), false);
    }

    /** Returns the stored order for a repeated key, or rejects a key reused for a different request. */
    static PurchaseOutcome replay(PurchaseOrder previous, PurchaseCommand command) {
        if (!previous.matches(command)) {
            throw new IdempotencyKeyReusedException(command.idempotencyKey());
        }
        return new PurchaseOutcome(OrderView.of(previous), true);
    }
}
