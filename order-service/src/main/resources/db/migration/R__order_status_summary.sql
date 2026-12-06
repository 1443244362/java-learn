-- 可重复迁移：视图定义变化时重新执行，不改变 schema version。
-- 适合视图、存储过程、函数、权限等“每次都要保证是最终形态”的对象。
CREATE OR REPLACE VIEW order_status_summary AS
SELECT status,
       COUNT(*)         AS order_count,
       SUM(total_amount) AS total_amount
FROM orders
GROUP BY status;
