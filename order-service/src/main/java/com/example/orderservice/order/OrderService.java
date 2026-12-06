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
        orderMapper.insert(order);
        return toResponse(order);
    }

    public Optional<OrderResponse> findById(Long id) {
        return Optional.ofNullable(orderMapper.findById(id))
                .map(OrderService::toResponse);
    }

    private static OrderResponse toResponse(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getProductName(),
                order.getQuantity(),
                order.getTotalAmount(),
                order.getStatus()
        );
    }
}
