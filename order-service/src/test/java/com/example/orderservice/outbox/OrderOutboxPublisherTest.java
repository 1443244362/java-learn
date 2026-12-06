package com.example.orderservice.outbox;

import com.example.orderservice.order.OrderCreatedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderOutboxPublisherTest {

    @Mock
    private OrderOutboxMapper outboxMapper;

    @Mock
    private OrderEventPublisher eventPublisher;

    @Test
    void marksEventSentAfterSuccessfulPublish() {
        OrderOutboxEvent row = row(1L, 0);
        when(outboxMapper.findPending(20)).thenReturn(List.of(row));
        when(outboxMapper.markSent(1L)).thenReturn(1);

        int sent = new OrderOutboxPublisher(outboxMapper, eventPublisher, 20).publishBatch();

        assertThat(sent).isEqualTo(1);
        verify(eventPublisher).publish(any(OrderCreatedEvent.class));
        verify(outboxMapper).markSent(1L);
    }

    @Test
    void schedulesRetryWhenPublishFails() {
        OrderOutboxEvent row = row(2L, 0);
        when(outboxMapper.findPending(20)).thenReturn(List.of(row));
        doThrow(new IllegalStateException("broker down"))
                .when(eventPublisher).publish(any(OrderCreatedEvent.class));

        int sent = new OrderOutboxPublisher(outboxMapper, eventPublisher, 20).publishBatch();

        assertThat(sent).isZero();
        verify(outboxMapper).markFailed(eq(2L), eq(1), any(LocalDateTime.class));
    }

    private static OrderOutboxEvent row(Long id, int retryCount) {
        OrderOutboxEvent event = new OrderOutboxEvent();
        event.setId(id);
        event.setEventId("event-" + id);
        event.setAggregateId(100L + id);
        event.setEventType("ORDER_CREATED");
        event.setProductName("键盘");
        event.setQuantity(1);
        event.setTotalAmount(new BigDecimal("19.90"));
        event.setOccurredAt(LocalDateTime.now());
        event.setStatus("PENDING");
        event.setRetryCount(retryCount);
        event.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        return event;
    }
}
