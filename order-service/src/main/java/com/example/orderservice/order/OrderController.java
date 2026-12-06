package com.example.orderservice.order;

import com.example.orderservice.common.ApiResponse;
import com.example.orderservice.common.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** HTTP 请求入口：负责路由和 HTTP 状态码，不承载订单业务规则。 */
@Validated
@RestController
@RequestMapping("/api/orders")
@Tag(name = "订单", description = "订单创建、查询、状态流转与分页")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @Operation(summary = "分页查询订单", description = "page 从 0 开始，size 最大 100；status 可选")
    @GetMapping
    public ApiResponse<PageResponse<OrderResponse>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) OrderStatus status) {
        return ApiResponse.success(orderService.findPage(status, page, size));
    }

    @Operation(summary = "创建订单", description = "可选 Idempotency-Key 头保证重复请求只创建一次")
    @PostMapping
    public ResponseEntity<ApiResponse<OrderResponse>> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest request) {
        OrderResponse created = orderService.create(request, idempotencyKey);
        return ResponseEntity.created(URI.create("/api/orders/" + created.id()))
                .body(ApiResponse.success(created));
    }

    @Operation(summary = "修改订单状态", description = "必须带 version 做乐观锁；非法流转或版本过期返回 409")
    @PatchMapping("/{id}/status")
    public ResponseEntity<ApiResponse<OrderResponse>> updateStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderStatusRequest request) {
        return ResponseEntity.ok(ApiResponse.success(orderService.updateStatus(id, request)));
    }

    @Operation(summary = "按 id 查询订单")
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<OrderResponse>> getById(@PathVariable Long id) {
        return orderService.findById(id)
                .map(order -> ResponseEntity.ok(ApiResponse.success(order)))
                .orElseGet(() -> ResponseEntity.status(404)
                        .body(ApiResponse.failure(ErrorCode.ORDER_NOT_FOUND, "订单不存在：" + id)));
    }
}
