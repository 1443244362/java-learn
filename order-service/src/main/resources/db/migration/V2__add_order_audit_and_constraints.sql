-- V2：补审计字段、乐观锁版本号、业务约束和查询索引。
ALTER TABLE orders
    ADD COLUMN updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at,
    ADD COLUMN version    INT       NOT NULL DEFAULT 0 AFTER updated_at;

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_quantity CHECK (quantity > 0),
    ADD CONSTRAINT chk_orders_total_amount CHECK (total_amount >= 0),
    ADD CONSTRAINT chk_orders_status CHECK (status IN ('CREATED', 'PAID', 'CANCELLED', 'COMPLETED'));

CREATE INDEX idx_orders_status_created_at ON orders (status, created_at);
