package com.flashguard.ordering;

import com.flashguard.catalog.Product;
import com.flashguard.catalog.ProductNotFoundException;
import com.flashguard.catalog.ProductRepository;
import com.flashguard.ordering.api.OrderView;
import com.flashguard.ordering.api.SalesSummaryView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderQueryService {

    private final PurchaseOrderRepository orders;
    private final ProductRepository products;

    public OrderQueryService(PurchaseOrderRepository orders, ProductRepository products) {
        this.orders = orders;
        this.products = products;
    }

    @Transactional(readOnly = true)
    public OrderView get(long orderId) {
        return orders.findById(orderId).map(OrderView::of).orElseThrow(() -> new OrderNotFoundException(orderId));
    }

    /** Current stock plus totals of all orders, read in one transaction for a consistent snapshot. */
    @Transactional(readOnly = true)
    public SalesSummaryView salesSummary(long productId) {
        Product product = products.findById(productId).orElseThrow(() -> new ProductNotFoundException(productId));
        SalesTotals totals = orders.totalsForProduct(productId);
        return new SalesSummaryView(productId, product.getStockQuantity(), totals.orders(), totals.units());
    }
}
