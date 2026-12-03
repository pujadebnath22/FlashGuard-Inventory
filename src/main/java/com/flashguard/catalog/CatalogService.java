package com.flashguard.catalog;

import com.flashguard.catalog.api.CreateProductRequest;
import com.flashguard.catalog.api.PageView;
import com.flashguard.catalog.api.ProductView;
import java.time.Clock;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Product administration and lookup. Purchases do not go through this service; see
 * {@code com.flashguard.ordering.PurchaseService}.
 *
 * <p>Restock and status changes are single optimistic-locked transactions without retries: if one
 * races with a purchase, the caller gets {@code 409 CONCURRENT_UPDATE} and can retry.
 */
@Service
public class CatalogService {

    private final ProductRepository products;
    private final Clock clock;

    public CatalogService(ProductRepository products, Clock clock) {
        this.products = products;
        this.clock = clock;
    }

    @Transactional
    public ProductView create(CreateProductRequest request) {
        if (products.existsBySku(request.sku())) {
            throw new DuplicateSkuException(request.sku());
        }
        ProductStatus status = request.status() == null ? ProductStatus.ACTIVE : request.status();
        try {
            Product saved = products.saveAndFlush(
                    new Product(request.sku(), request.name(), request.initialStock(), status, clock.instant()));
            return ProductView.of(saved);
        } catch (DataIntegrityViolationException raceOnUniqueSku) {
            // Another request inserted the same SKU between the existence check and this insert.
            throw new DuplicateSkuException(request.sku());
        }
    }

    @Transactional(readOnly = true)
    public ProductView get(long productId) {
        return ProductView.of(find(productId));
    }

    @Transactional(readOnly = true)
    public PageView<ProductView> list(Pageable pageable) {
        return PageView.of(products.findAll(pageable).map(ProductView::of));
    }

    @Transactional
    public ProductView restock(long productId, int quantity) {
        Product product = find(productId);
        product.restock(quantity, clock.instant());
        return ProductView.of(products.saveAndFlush(product));
    }

    @Transactional
    public ProductView changeStatus(long productId, ProductStatus status) {
        Product product = find(productId);
        product.changeStatus(status, clock.instant());
        return ProductView.of(products.saveAndFlush(product));
    }

    private Product find(long productId) {
        return products.findById(productId).orElseThrow(() -> new ProductNotFoundException(productId));
    }
}
