-- 创建订单的幂等记录：同一个 Idempotency-Key 只对应一个订单。
CREATE TABLE order_idempotency
(
    idempotency_key VARCHAR(64) NOT NULL,
    order_id        BIGINT      NOT NULL,
    created_at      TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (idempotency_key),
    CONSTRAINT fk_order_idempotency_order
        FOREIGN KEY (order_id) REFERENCES orders (id)
);
