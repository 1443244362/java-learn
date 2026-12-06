package com.example.orderservice.order;

import com.example.orderservice.common.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderControllerTest {

    private OrderService orderService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new OrderController(orderService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void listsOrdersWithPageMetadata() throws Exception {
        when(orderService.findPage(null, 0, 20)).thenReturn(new PageResponse<>(
                List.of(new OrderResponse(1L, "键盘", 1, new BigDecimal("19.90"), "CREATED", 0)),
                0, 20, 1, 1));

        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.items[0].id").value(1))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1));
    }

    @Test
    void createsOrderAndReturns201WithLocation() throws Exception {
        when(orderService.create(any(CreateOrderRequest.class), any()))
                .thenReturn(new OrderResponse(7L, "键盘", 2, new BigDecimal("199.00"), "CREATED", 0));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productName":"键盘","quantity":2,"totalAmount":199.00}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/orders/7"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(7));
    }

    @Test
    void passesIdempotencyKeyHeaderToService() throws Exception {
        when(orderService.create(any(CreateOrderRequest.class), eq("key-1")))
                .thenReturn(new OrderResponse(7L, "键盘", 1, new BigDecimal("19.90"), "CREATED", 0));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productName":"键盘","quantity":1,"totalAmount":19.90}
                                """))
                .andExpect(status().isCreated());

        verify(orderService).create(any(CreateOrderRequest.class), eq("key-1"));
    }

    @Test
    void rejectsBlankProductNameBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productName":"   ","quantity":1,"totalAmount":19.90}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("商品名不能为空")));
    }

    @Test
    void rejectsQuantityBelowOne() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productName":"键盘","quantity":0,"totalAmount":19.90}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("数量至少为 1")));
    }

    @Test
    void updatesOrderStatusAndReturnsNewVersion() throws Exception {
        when(orderService.updateStatus(eq(1001L), any(UpdateOrderStatusRequest.class)))
                .thenReturn(new OrderResponse(1001L, "键盘", 1, new BigDecimal("19.90"), "PAID", 1));

        mockMvc.perform(patch("/api/orders/1001/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PAID","version":0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.version").value(1));
    }

    @Test
    void returns404WhenUpdatingMissingOrder() throws Exception {
        when(orderService.updateStatus(eq(99L), any(UpdateOrderStatusRequest.class)))
                .thenThrow(new OrderNotFoundException(99L));

        mockMvc.perform(patch("/api/orders/99/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PAID","version":0}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message", containsString("99")));
    }

    @Test
    void returns409WhenStateTransitionIsIllegal() throws Exception {
        when(orderService.updateStatus(eq(1001L), any(UpdateOrderStatusRequest.class)))
                .thenThrow(new OrderStateException("不允许从 CANCELLED 变更为 PAID"));

        mockMvc.perform(patch("/api/orders/1001/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"PAID","version":0}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("CANCELLED")));
    }

    @Test
    void returns400WhenStatusIsUnknown() throws Exception {
        mockMvc.perform(patch("/api/orders/1001/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"SHIPPED","version":0}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void returnsOrderWhenFound() throws Exception {
        when(orderService.findById(1001L))
                .thenReturn(Optional.of(new OrderResponse(1001L, "键盘", 1, new BigDecimal("19.90"), "CREATED", 0)));

        mockMvc.perform(get("/api/orders/1001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(1001))
                .andExpect(jsonPath("$.data.productName").value("键盘"));
    }

    @Test
    void returns404WhenMissing() throws Exception {
        when(orderService.findById(99L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/orders/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("订单不存在：99"));
    }

    @Test
    void returns400WhenIdIsNotNumber() throws Exception {
        mockMvc.perform(get("/api/orders/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message", containsString("参数格式错误")));
    }
}
