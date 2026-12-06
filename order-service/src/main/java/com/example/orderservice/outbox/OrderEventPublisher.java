package com.example.orderservice.outbox;

import com.example.orderservice.order.OrderCreatedEvent;

/**
 * 消息发布抽象。生产实现可以是 RocketMQ/Kafka/RabbitMQ 的 producer；
 * 本项目没有 broker，用日志实现保证本地可运行。
 */
public interface OrderEventPublisher {

    void publish(OrderCreatedEvent event);
}
