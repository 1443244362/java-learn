package com.example.orderservice.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Outbox 轮询发布器：先投递，再标记 SENT。
 *
 * <p>如果“投递成功、标记失败”，同一事件下次会被再次投递；所以消费端必须按 eventId 幂等。
 * 这是 at-least-once，不是 exactly-once。</p>
 */
@Component
@ConditionalOnProperty(name = "app.outbox.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class OrderOutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderOutboxPublisher.class);

    private final OrderOutboxMapper outboxMapper;
    private final OrderEventPublisher eventPublisher;
    private final int batchSize;

    public OrderOutboxPublisher(OrderOutboxMapper outboxMapper,
                                OrderEventPublisher eventPublisher,
                                @Value("${app.outbox.batch-size:20}") int batchSize) {
        this.outboxMapper = outboxMapper;
        this.eventPublisher = eventPublisher;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:2000}")
    public void publishPending() {
        publishBatch();
    }

    /**
     * 返回本次成功投递的条数，方便测试和手动触发。
     */
    public int publishBatch() {
        List<OrderOutboxEvent> pending = outboxMapper.findPending(batchSize);
        int sent = 0;
        for (OrderOutboxEvent row : pending) {
            try {
                eventPublisher.publish(row.toEvent());
                outboxMapper.markSent(row.getId());
                sent++;
            } catch (Exception ex) {
                int retryCount = row.getRetryCount() == null ? 1 : row.getRetryCount() + 1;
                long delaySeconds = Math.min(60, 1L << Math.min(retryCount, 6));
                outboxMapper.markFailed(row.getId(), retryCount, LocalDateTime.now().plusSeconds(delaySeconds));
                log.warn("publish failed, eventId={}, retryCount={}, nextRetryIn={}s",
                        row.getEventId(), retryCount, delaySeconds, ex);
            }
        }
        return sent;
    }
}
