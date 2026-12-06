package com.example.orderservice.outbox;

import com.example.orderservice.order.OrderCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 本地日志发布器：没有真实 MQ 时也能跑通 outbox 的“写入-投递-标记”流程。
 * 生产环境的职责相同，只是把 log.info 换成 producer.send。
 */
@Component
public class LoggingOrderEventPublisher implements OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LoggingOrderEventPublisher.class);

    @Override
    public void publish(OrderCreatedEvent event) {
        log.info("publish order-created eventId={} orderId={} product={} quantity={}",
                event.eventId(), event.orderId(), event.productName(), event.quantity());
    }
}
