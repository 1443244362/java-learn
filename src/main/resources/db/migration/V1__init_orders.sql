CREATE TABLE orders
(
    id           BIGINT         NOT NULL AUTO_INCREMENT,
    product_name VARCHAR(120)   NOT NULL COMMENT '商品名',
    quantity     INT            NOT NULL COMMENT '数量',
    total_amount DECIMAL(12, 2) NOT NULL COMMENT '总金额',
    status       VARCHAR(20)    NOT NULL DEFAULT 'CREATED' COMMENT '订单状态',
    created_at   TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at   TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    version      INT            NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    PRIMARY KEY (id),
    CONSTRAINT chk_orders_quantity CHECK (quantity > 0),
    CONSTRAINT chk_orders_total_amount CHECK (total_amount >= 0),
    CONSTRAINT chk_orders_status CHECK (status IN ('CREATED', 'PAID', 'CANCELLED', 'COMPLETED')),
    INDEX idx_orders_status_created_at (status, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT ='订单表';
