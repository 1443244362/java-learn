package com.example.orderservice.integration;

import com.example.orderservice.common.ApiResponse;
import com.example.orderservice.order.OrderNotFoundException;
import com.example.orderservice.order.OrderResponse;
import com.example.orderservice.order.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 跨服务查询/预占的最小示例。
 *
 * <p>放在独立 Controller，避免把远程调用塞进订单核心 Service；
 * 真实项目这一层通常叫 application service / BFF / orchestration。</p>
 */
@RestController
@RequestMapping("/api/orders")
@Tag(name = "订单集成", description = "订单与商品、库存服务的协作")
public class OrderIntegrationController {

    private final OrderService orderService;
    private final ProductClient productClient;
    private final InventoryClient inventoryClient;

    public OrderIntegrationController(OrderService orderService,
                                      ProductClient productClient,
                                      InventoryClient inventoryClient) {
        this.orderService = orderService;
        this.productClient = productClient;
        this.inventoryClient = inventoryClient;
    }

    @Operation(summary = "查询订单详情（聚合商品服务）")
    @GetMapping("/{id}/detail")
    public ApiResponse<OrderDetail> detail(@PathVariable Long id) {
        OrderResponse order = requireOrder(id);
        var product = productClient.findByName(order.productName());
        return ApiResponse.success(new OrderDetail(order, product.orElse(null), product.isPresent()));
    }

    @Operation(summary = "预占订单商品库存", description = "调用 inventory-service；库存不足返回 409")
    @PostMapping("/{id}/reserve-stock")
    public ApiResponse<InventoryClient.InventoryView> reserveStock(@PathVariable Long id) {
        OrderResponse order = requireOrder(id);
        ProductClient.ProductView product = productClient.findByName(order.productName())
                .orElseThrow(() -> new ProductNotResolvedException(order.productName()));
        return ApiResponse.success(inventoryClient.reserve(product.id(), order.quantity()));
    }

    private OrderResponse requireOrder(Long id) {
        return orderService.findById(id).orElseThrow(() -> new OrderNotFoundException(id));
    }
}
