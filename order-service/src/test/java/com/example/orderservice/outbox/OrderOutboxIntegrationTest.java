package com.example.orderservice.outbox;

import com.example.orderservice.order.CreateOrderRequest;
import com.example.orderservice.order.OrderResponse;
import com.example.orderservice.order.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "app.outbox.scheduling-enabled=false")
@Transactional
class OrderOutboxIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderOutboxMapper outboxMapper;

    @Test
    void createWritesPendingEventAndPublisherMarksItSent() {
        String key = "outbox-test-" + UUID.randomUUID();
        OrderResponse order = orderService.create(
                new CreateOrderRequest("outbox-键盘", 1, new BigDecimal("29.90")), key);

        List<OrderOutboxEvent> pending = outboxMapper.findPending(100);
        OrderOutboxEvent row = pending.stream()
                .filter(event -> event.getAggregateId().equals(order.id()))
                .findFirst()
                .orElseThrow();

        assertThat(row.getStatus()).isEqualTo("PENDING");
        assertThat(row.getEventType()).isEqualTo("ORDER_CREATED");
        assertThat(row.getEventId()).isNotBlank();

        OrderOutboxPublisher publisher = new OrderOutboxPublisher(outboxMapper, event -> {
        }, 100);
        publisher.publishBatch();

        List<OrderOutboxEvent> after = outboxMapper.findPending(100);
        assertThat(after).noneMatch(event -> event.getId().equals(row.getId()));
    }
}
