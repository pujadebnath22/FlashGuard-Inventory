package com.flashguard.catalog;

import com.flashguard.catalog.api.CreateProductRequest;
import com.flashguard.catalog.api.PageView;
import com.flashguard.catalog.api.ProductView;
import com.flashguard.catalog.api.RestockRequest;
import com.flashguard.catalog.api.StatusChangeRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final CatalogService catalog;

    public ProductController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @PostMapping
    public ResponseEntity<ProductView> create(@Valid @RequestBody CreateProductRequest request) {
        ProductView created = catalog.create(request);
        return ResponseEntity.created(URI.create("/api/products/" + created.id())).body(created);
    }

    @GetMapping("/{productId}")
    public ProductView get(@PathVariable long productId) {
        return catalog.get(productId);
    }

    @GetMapping
    public PageView<ProductView> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.list(PageRequest.of(page, size, Sort.by("id")));
    }

    @PostMapping("/{productId}/restock")
    public ProductView restock(@PathVariable long productId, @Valid @RequestBody RestockRequest request) {
        return catalog.restock(productId, request.quantity());
    }

    @PutMapping("/{productId}/status")
    public ProductView changeStatus(@PathVariable long productId, @Valid @RequestBody StatusChangeRequest request) {
        return catalog.changeStatus(productId, request.status());
    }
}
