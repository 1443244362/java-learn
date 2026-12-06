package com.example.orderservice.order;

import com.example.orderservice.outbox.OrderOutboxService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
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
    private final OrderIdempotencyMapper idempotencyMapper;
    private final OrderOutboxService outboxService;

    public OrderService(OrderMapper orderMapper,
                        OrderIdempotencyMapper idempotencyMapper,
                        OrderOutboxService outboxService) {
        this.orderMapper = orderMapper;
        this.idempotencyMapper = idempotencyMapper;
        this.outboxService = outboxService;
    }

    @Transactional
    public OrderResponse create(CreateOrderRequest request) {
        return create(request, null);
    }

    /**
     * 创建订单；带幂等键时，同一个键只会真正创建一次。
     *
     * <p>先查幂等表，命中就直接返回第一次创建的订单；未命中则插入订单和幂等记录。
     * 两者在同一事务中，任何一步失败都会一起回滚。</p>
     */
    @Transactional
    public OrderResponse create(CreateOrderRequest request, String idempotencyKey) {
        String key = normalizeKey(idempotencyKey);

        if (key != null) {
            Long existingOrderId = idempotencyMapper.findOrderIdByKey(key);
            if (existingOrderId != null) {
                Order existing = orderMapper.findById(existingOrderId);
                if (existing == null) {
                    throw new IllegalStateException("幂等记录指向不存在的订单：" + existingOrderId);
                }
                return toResponse(existing);
            }
        }

        Order order = new Order();
        order.setProductName(request.productName());
        order.setQuantity(request.quantity());
        order.setTotalAmount(request.totalAmount());
        order.setStatus(OrderStatus.CREATED.name());
        order.setVersion(0);
        orderMapper.insert(order);

        if (key != null) {
            try {
                idempotencyMapper.insert(key, order.getId());
            } catch (DuplicateKeyException exception) {
                // 并发下另一个请求先写入了同一个 key；当前事务回滚，客户端重试即可读到第一次结果。
                throw new IdempotencyConflictException(key);
            }
        }

        // 与订单插入、幂等记录同属一个事务：订单落库则事件一定落库。
        outboxService.append(OrderCreatedEvent.of(order));

        return toResponse(order);
    }

    private static String normalizeKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return null;
        }
        String key = idempotencyKey.trim();
        if (key.length() > 64) {
            throw new InvalidIdempotencyKeyException("幂等键不能超过 64 个字符");
        }
        return key;
    }

    public Optional<OrderResponse> findById(Long id) {
        return Optional.ofNullable(orderMapper.findById(id))
                .map(OrderService::toResponse);
    }

    public PageResponse<OrderResponse> findPage(OrderStatus status, int page, int size) {
        String statusValue = status == null ? null : status.name();
        long offset = (long) page * size;
        List<Order> rows = orderMapper.findPage(statusValue, offset, size);
        long total = orderMapper.count(statusValue);
        int totalPages = total == 0 ? 0 : (int) ((total + size - 1) / size);

        return new PageResponse<>(
                rows.stream().map(OrderService::toResponse).toList(),
                page,
                size,
                total,
                totalPages
        );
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
