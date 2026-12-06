CREATE TABLE order_outbox (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_id     VARCHAR(64)  NOT NULL,
    aggregate_id BIGINT       NOT NULL,
    event_type   VARCHAR(50)  NOT NULL,
    product_name VARCHAR(120) NOT NULL,
    quantity     INT          NOT NULL,
    total_amount DECIMAL(12, 2) NOT NULL,
    occurred_at  TIMESTAMP    NOT NULL,
    status       VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    retry_count  INT          NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at      TIMESTAMP    NULL,
    CONSTRAINT uk_order_outbox_event_id UNIQUE (event_id),
    INDEX idx_order_outbox_pending (status, next_retry_at, id)
);
