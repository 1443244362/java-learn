-- V1：初始订单表（与项目早期手工建的结构一致）。
-- 新环境会从这里开始；已有该表的环境通过 flyway.baseline-on-migrate 跳过本版本。
CREATE TABLE orders (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    product_name  VARCHAR(120)   NOT NULL,
    quantity      INT            NOT NULL,
    total_amount  DECIMAL(12, 2) NOT NULL,
    status        VARCHAR(30)    NOT NULL,
    created_at    TIMESTAMP      NOT NULL DEFAULT CURRENT_TIMESTAMP
);
