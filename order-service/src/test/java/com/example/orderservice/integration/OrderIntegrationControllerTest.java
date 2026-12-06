package com.example.orderservice.integration;

import com.example.orderservice.common.GlobalExceptionHandler;
import com.example.orderservice.order.OrderResponse;
import com.example.orderservice.order.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderIntegrationController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class OrderIntegrationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private ProductClient productClient;

    @MockitoBean
    private InventoryClient inventoryClient;

    private static final OrderResponse ORDER =
            new OrderResponse(1L, "机械键盘", 1, new BigDecimal("299.00"), "CREATED", 0);

    @Test
    void detailAggregatesProduct() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName("机械键盘"))
                .thenReturn(Optional.of(new ProductClient.ProductView(1L, "机械键盘", new BigDecimal("299.00"))));

        mockMvc.perform(get("/api/orders/1/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.order.id").value(1))
                .andExpect(jsonPath("$.data.product.name").value("机械键盘"))
                .andExpect(jsonPath("$.data.productResolved").value(true));
    }

    @Test
    void detailStillWorksWhenProductMissing() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName(anyString())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/orders/1/detail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.productResolved").value(false))
                .andExpect(jsonPath("$.data.product").doesNotExist());
    }

    @Test
    void reserveStockCallsInventory() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName("机械键盘"))
                .thenReturn(Optional.of(new ProductClient.ProductView(1L, "机械键盘", new BigDecimal("299.00"))));
        when(inventoryClient.reserve(1L, 1))
                .thenReturn(new InventoryClient.InventoryView(1L, 9, 1));

        mockMvc.perform(post("/api/orders/1/reserve-stock"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.productId").value(1))
                .andExpect(jsonPath("$.data.available").value(9));
    }

    @Test
    void reserveStockReturns409WhenInventoryConflicts() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName("机械键盘"))
                .thenReturn(Optional.of(new ProductClient.ProductView(1L, "机械键盘", new BigDecimal("299.00"))));
        when(inventoryClient.reserve(1L, 1)).thenThrow(new StockConflictException(1L, 1));

        mockMvc.perform(post("/api/orders/1/reserve-stock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_STOCK"));
    }

    @Test
    void reserveStockReturns502WhenInventoryIsDown() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName("机械键盘"))
                .thenReturn(Optional.of(new ProductClient.ProductView(1L, "机械键盘", new BigDecimal("299.00"))));
        when(inventoryClient.reserve(1L, 1))
                .thenThrow(new RemoteServiceException("inventory-service", 0, new RuntimeException("down")));

        mockMvc.perform(post("/api/orders/1/reserve-stock"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"));
    }

    @Test
    void reserveStockReturns503WhenCircuitIsOpen() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName("机械键盘"))
                .thenReturn(Optional.of(new ProductClient.ProductView(1L, "机械键盘", new BigDecimal("299.00"))));
        when(inventoryClient.reserve(1L, 1)).thenThrow(new CircuitOpenException("inventory-service"));

        mockMvc.perform(post("/api/orders/1/reserve-stock"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("下游服务已熔断：inventory-service"));
    }

    @Test
    void reserveStockReturns404WhenProductMissing() throws Exception {
        when(orderService.findById(1L)).thenReturn(Optional.of(ORDER));
        when(productClient.findByName(anyString())).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/orders/1/reserve-stock"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOUND"));
    }

    @Test
    void detailReturns404WhenOrderMissing() throws Exception {
        when(orderService.findById(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/orders/99/detail"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }
}
