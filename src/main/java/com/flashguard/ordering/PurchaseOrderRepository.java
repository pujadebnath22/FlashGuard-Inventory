package com.flashguard.ordering;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {

    /** Idempotency keys are scoped to the customer: the same key from two customers means two requests. */
    Optional<PurchaseOrder> findByCustomerIdAndIdempotencyKey(String customerId, String idempotencyKey);

    @Query("select new com.flashguard.ordering.SalesTotals(count(o), coalesce(sum(o.quantity), 0L)) "
            + "from PurchaseOrder o where o.productId = :productId")
    SalesTotals totalsForProduct(@Param("productId") long productId);
}
