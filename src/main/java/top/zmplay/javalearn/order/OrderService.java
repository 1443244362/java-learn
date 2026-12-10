package top.zmplay.javalearn.order;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import top.zmplay.javalearn.common.PageResponse;
import top.zmplay.javalearn.common.exception.OrderNotFoundException;
import top.zmplay.javalearn.common.exception.OrderStateException;
import top.zmplay.javalearn.common.exception.OrderVersionConflictException;
import top.zmplay.javalearn.order.dto.CreateOrderRequest;
import top.zmplay.javalearn.order.dto.OrderResponse;
import top.zmplay.javalearn.order.dto.UpdateOrderStatusRequest;

import java.util.List;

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
        return toResponse(orderMapper.selectById(order.getId()));
    }

    public OrderResponse findById(Long id) {
        Order order = orderMapper.selectById(id);
        if (order == null) {
            throw new OrderNotFoundException(id);
        }
        return toResponse(order);
    }

    public PageResponse<OrderResponse> findPage(OrderStatus status, int page, int size) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(status != null, Order::getStatus, status == null ? null : status.name())
                .orderByDesc(Order::getCreatedAt)
                .orderByDesc(Order::getId);

        Page<Order> result = orderMapper.selectPage(new Page<>(page + 1L, size), wrapper);
        List<OrderResponse> items = result.getRecords().stream().map(this::toResponse).toList();
        return PageResponse.of(items, page, size, result.getTotal());
    }

    @Transactional
    public OrderResponse updateStatus(Long id, UpdateOrderStatusRequest request) {
        Order current = orderMapper.selectById(id);
        if (current == null) {
            throw new OrderNotFoundException(id);
        }

        OrderStatus from = OrderStatus.valueOf(current.getStatus());
        OrderStatus to = request.status();
        if (!from.canTransitionTo(to)) {
            throw new OrderStateException(from.name(), to.name());
        }

        int updated = orderMapper.updateStatus(id, to.name(), request.version());
        if (updated == 0) {
            throw new OrderVersionConflictException(id);
        }
        return toResponse(orderMapper.selectById(id));
    }

    private OrderResponse toResponse(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getProductName(),
                order.getQuantity(),
                order.getTotalAmount(),
                OrderStatus.valueOf(order.getStatus()),
                order.getCreatedAt(),
                order.getVersion());
    }
}
