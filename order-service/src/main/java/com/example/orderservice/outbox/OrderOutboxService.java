package com.example.orderservice.outbox;

import com.example.orderservice.order.OrderCreatedEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 把“业务写入”和“待投递事件”放在同一个本地事务里。
 * 这是 outbox 的核心：订单和事件要么都成功，要么都回滚，不会出现“订单成功、消息丢了”。
 */
@Service
public class OrderOutboxService {

    private final OrderOutboxMapper outboxMapper;

    public OrderOutboxService(OrderOutboxMapper outboxMapper) {
        this.outboxMapper = outboxMapper;
    }

    @Transactional
    public void append(OrderCreatedEvent event) {
        outboxMapper.insert(OrderOutboxEvent.pending(event));
    }
}
