package com.example.orderservice.order;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 订单业务层。
 *
 * <p>负责把持久层实体 {@link Order} 转成接口 DTO {@link OrderResponse}，
 * 避免 Controller 或 Mapper 直接依赖数据库结构。</p>
 */
@Service
public class OrderService {

    private final OrderMapper orderMapper;

    public OrderService(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Transactional
    public OrderResponse create(CreateOrderRequest request) {
        Order order = new Order();
        order.setProductName(request.productName());
        order.setQuantity(request.quantity());
        order.setTotalAmount(request.totalAmount());
        order.setStatus(OrderStatus.CREATED.name());
        order.setVersion(0);
        orderMapper.insert(order);
        return toResponse(order);
    }

    public Optional<OrderResponse> findById(Long id) {
        return Optional.ofNullable(orderMapper.findById(id))
                .map(OrderService::toResponse);
    }

    /**
     * 修改订单状态：先校验状态机，再用 version 做乐观锁。
     *
     * <p>更新条件带 {@code version = ?}，如果影响行数为 0，说明读取之后
     * 有别的请求改过这条记录，当前请求不能覆盖，返回冲突。</p>
     */
    @Transactional
    public OrderResponse updateStatus(Long id, UpdateOrderStatusRequest request) {
        Order current = orderMapper.findById(id);
        if (current == null) {
            throw new OrderNotFoundException(id);
        }

        OrderStatus currentStatus = OrderStatus.valueOf(current.getStatus());
        if (!currentStatus.canTransitionTo(request.status())) {
            throw new OrderStateException(
                    "不允许从 " + currentStatus + " 变更为 " + request.status());
        }

        int updated = orderMapper.updateStatus(id, request.status().name(), request.version());
        if (updated == 0) {
            throw new OrderVersionConflictException(id);
        }

        return toResponse(orderMapper.findById(id));
    }

    private static OrderResponse toResponse(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getProductName(),
                order.getQuantity(),
                order.getTotalAmount(),
                order.getStatus(),
                order.getVersion()
        );
    }
}
