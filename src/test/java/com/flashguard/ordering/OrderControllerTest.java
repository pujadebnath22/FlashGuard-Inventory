package com.flashguard.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.flashguard.catalog.InsufficientStockException;
import com.flashguard.locking.InventoryBusyException;
import com.flashguard.ordering.api.OrderView;
import com.flashguard.ordering.api.SalesSummaryView;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(OrderController.class)
class OrderControllerTest {

    private static final OrderView ORDER =
            new OrderView(55L, 9L, "alice", 2, Instant.parse("2026-02-02T12:00:00Z"));

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PurchaseService purchases;

    @MockitoBean
    private OrderQueryService queries;

    @Test
    void newOrderReturns201WithLocation() throws Exception {
        when(purchases.purchase(any())).thenReturn(new PurchaseOutcome(ORDER, false));

        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":2}")
                        .header("Idempotency-Key", "order-0001"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/55"))
                .andExpect(jsonPath("$.id").value(55))
                .andExpect(jsonPath("$.createdAt").value("2026-02-02T12:00:00Z"));

        ArgumentCaptor<PurchaseCommand> command = ArgumentCaptor.forClass(PurchaseCommand.class);
        verify(purchases).purchase(command.capture());
        assertThat(command.getValue()).isEqualTo(new PurchaseCommand(9L, "alice", 2, "order-0001"));
    }

    @Test
    void replayedOrderReturns200AndMarksTheReplay() throws Exception {
        when(purchases.purchase(any())).thenReturn(new PurchaseOutcome(ORDER, true));

        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":2}")
                        .header("Idempotency-Key", "order-0001"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(55));
    }

    @Test
    void invalidBodyReturnsFieldErrors() throws Exception {
        mvc.perform(order("{\"productId\":-1,\"customerId\":\"\",\"quantity\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("productId")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("customerId")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("quantity")));
        verifyNoInteractions(purchases);
    }

    @Test
    void invalidIdempotencyKeyIsRejected() throws Exception {
        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":1}")
                        .header("Idempotency-Key", "bad key!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(purchases);
    }

    @Test
    void malformedJsonIsRejected() throws Exception {
        mvc.perform(order("{\"productId\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void trailingContentAfterTheJsonValueIsRejected() throws Exception {
        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":1} {\"quantity\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        verifyNoInteractions(purchases);
    }

    @Test
    void insufficientStockReturns409WithAvailableQuantity() throws Exception {
        when(purchases.purchase(any())).thenThrow(new InsufficientStockException(9L, 2, 1));

        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":2}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.type").value("urn:flashguard:problem:insufficient-stock"))
                .andExpect(jsonPath("$.available").value(1))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void busyInventoryReturns503WithRetryAfter() throws Exception {
        when(purchases.purchase(any())).thenThrow(new InventoryBusyException(9L, Duration.ofSeconds(2)));

        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":1}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "2"))
                .andExpect(jsonPath("$.code").value("INVENTORY_BUSY"));
    }

    @Test
    void unexpectedFailureDoesNotLeakInternals() throws Exception {
        when(purchases.purchase(any())).thenThrow(new IllegalStateException("jdbc password=hunter2"));

        mvc.perform(order("{\"productId\":9,\"customerId\":\"alice\",\"quantity\":1}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(content().string(not(containsString("hunter2"))));
    }

    @Test
    void getOrderAndSalesSummary() throws Exception {
        when(queries.get(55L)).thenReturn(ORDER);
        when(queries.salesSummary(9L)).thenReturn(new SalesSummaryView(9L, 8, 1, 2));

        mvc.perform(get("/api/orders/55")).andExpect(status().isOk()).andExpect(jsonPath("$.customerId").value("alice"));
        mvc.perform(get("/api/products/9/sales"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitsSold").value(2))
                .andExpect(jsonPath("$.stockQuantity").value(8));
    }

    @Test
    void missingOrderReturns404() throws Exception {
        when(queries.get(404L)).thenThrow(new OrderNotFoundException(404L));

        mvc.perform(get("/api/orders/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void nonNumericIdReturns400() throws Exception {
        mvc.perform(get("/api/orders/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    void unsupportedMethodReturns405WithCode() throws Exception {
        mvc.perform(delete("/api/orders/55"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.type").value("urn:flashguard:problem:method-not-allowed"));
    }

    @Test
    void unknownPathReturns404WithCode() throws Exception {
        mvc.perform(get("/api/nowhere"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.type").value("urn:flashguard:problem:not-found"));
    }

    private static MockHttpServletRequestBuilder order(String json) {
        return post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(json);
    }
}
