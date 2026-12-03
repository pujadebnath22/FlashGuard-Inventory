package com.flashguard.catalog;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.flashguard.catalog.api.CreateProductRequest;
import com.flashguard.catalog.api.PageView;
import com.flashguard.catalog.api.ProductView;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProductController.class)
class ProductControllerTest {

    private static final Instant NOW = Instant.parse("2026-02-02T12:00:00Z");
    private static final ProductView VIEW =
            new ProductView(9L, "PHONE-X", "Phone X", 100, ProductStatus.ACTIVE, true, 0, NOW, NOW);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CatalogService catalog;

    @Test
    void createReturns201AndDefaultsStatusInService() throws Exception {
        when(catalog.create(any())).thenReturn(VIEW);

        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"PHONE-X\",\"name\":\"Phone X\",\"initialStock\":100}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/products/9"))
                .andExpect(jsonPath("$.available").value(true));
        verify(catalog).create(new CreateProductRequest("PHONE-X", "Phone X", 100, null));
    }

    @Test
    void createValidatesSkuNameAndStock() throws Exception {
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"bad sku\",\"name\":\"\",\"initialStock\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("sku")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("name")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("initialStock")));
        verifyNoInteractions(catalog);
    }

    @Test
    void duplicateSkuReturns409() throws Exception {
        when(catalog.create(any())).thenThrow(new DuplicateSkuException("PHONE-X"));

        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"PHONE-X\",\"name\":\"Phone X\",\"initialStock\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_SKU"));
    }

    @Test
    void unknownStatusValueIsMalformed() throws Exception {
        mvc.perform(put("/api/products/9/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELETED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void getMissingProductReturns404() throws Exception {
        when(catalog.get(77L)).thenThrow(new ProductNotFoundException(77L));

        mvc.perform(get("/api/products/77"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"))
                .andExpect(jsonPath("$.productId").value(77));
    }

    @Test
    void listIsPagedAndBounded() throws Exception {
        when(catalog.list(any(Pageable.class))).thenReturn(new PageView<>(List.of(VIEW), 0, 20, 1, 1));

        mvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sku").value("PHONE-X"))
                .andExpect(jsonPath("$.totalItems").value(1));
        mvc.perform(get("/api/products").param("size", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void restockValidatesQuantity() throws Exception {
        mvc.perform(post("/api/products/9/restock").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("quantity")));
        verifyNoInteractions(catalog);
    }

    @Test
    void restockConflictReturns409() throws Exception {
        when(catalog.restock(anyLong(), anyInt())).thenThrow(new ObjectOptimisticLockingFailureException(Product.class, 9L));

        mvc.perform(post("/api/products/9/restock").contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":5}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_UPDATE"));
    }

    @Test
    void statusChangeDelegates() throws Exception {
        when(catalog.changeStatus(eq(9L), eq(ProductStatus.INACTIVE))).thenReturn(
                new ProductView(9L, "PHONE-X", "Phone X", 100, ProductStatus.INACTIVE, false, 1, NOW, NOW));

        mvc.perform(put("/api/products/9/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));
    }
}
