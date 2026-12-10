# Step 01：建表、Flyway 与数据库连接

> 目标：让项目第一次启动时就能安全地创建/升级数据库，而不是靠手工执行 SQL。

## 1. 这一步解决什么问题

订单系统最先需要的不是 Controller，而是一个**可重复、可迁移**的数据基础：

- 新同学拉下代码，能一条命令建表；
- 已有环境的表结构不会被重复创建；
- 后续字段变更（审计字段、乐观锁、索引）有版本记录，可回滚、可审计。

Egg 里常见的 `sequelize.sync()` 适合原型，但不适合需要版本化的生产库；Flyway 用 `V1__*.sql`、`V2__*.sql` 这样的迁移脚本记录 schema 演进。

## 2. 改动地图

```text
order-service/
├── pom.xml
├── src/main/resources/
│   ├── application.yaml
│   └── db/migration/
│       ├── V1__init.sql
│       └── V2__add_order_audit_and_constraints.sql
└── src/test/java/com/example/orderservice/OrderServiceApplicationTests.java
```

关键依赖：

- `spring-boot-flyway`：Boot 4 模块化后，Flyway 自动配置在这个模块里；
- `flyway-core` / `flyway-mysql`：迁移引擎和 MySQL 方言；
- `mysql-connector-j`：JDBC 驱动。

## 3. 关键配置

`application.yaml`：

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/java-learn?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai
    username: ${DB_USERNAME:zm}
    password: ${DB_PASSWORD}
  flyway:
    baseline-on-migrate: true
    baseline-version: 1
```

两个容易忽略的点：

1. **密码只从环境变量读取**。仓库里不出现真实密码，避免把本地配置提交进 Git。
2. `baseline-on-migrate` 不是“永远跳过迁移”。它只对**没有 Flyway 历史表、但已有业务表**的旧库生效：先打一个 V1 基线，再执行 V2。全新空库会正常从 V1 开始执行。

## 4. 迁移脚本

`V1__init.sql` 建最小订单表；`V2` 补：

- `updated_at`：审计时间，`ON UPDATE CURRENT_TIMESTAMP`；
- `version`：乐观锁版本号；
- 三个 CHECK：数量 > 0、金额 >= 0、状态只能是四个枚举值；
- `(status, created_at)` 联合索引：为后续“按状态分页”准备。

```sql
ALTER TABLE orders
    ADD COLUMN updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP AFTER created_at,
    ADD COLUMN version INT NOT NULL DEFAULT 0 AFTER updated_at;

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_quantity CHECK (quantity > 0),
    ADD CONSTRAINT chk_orders_total_amount CHECK (total_amount >= 0),
    ADD CONSTRAINT chk_orders_status
        CHECK (status IN ('CREATED', 'PAID', 'CANCELLED', 'COMPLETED'));

CREATE INDEX idx_orders_status_created_at ON orders (status, created_at);
```

## 5. 怎么验证

```powershell
cd order-service
$env:DB_PASSWORD='你的本地密码'
.\mvnw.cmd test
```

第一次启动日志里应看到：

```text
Successfully validated 2 migrations
Migrating schema `java-learn` to version "1 - init"
Migrating schema `java-learn` to version "2 - add order audit and constraints"
Successfully applied 2 migrations
```

到 MySQL 里确认：

```sql
SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
SHOW CREATE TABLE orders;
```

## 6. 常见坑

| 坑 | 现象 | 处理 |
|---|---|---|
| 只加 `flyway-core` | 启动不执行迁移 | Boot 4 要加 `spring-boot-flyway` |
| 已有表但无历史表 | 迁移报“table already exists” | 用 baseline，或手工建历史表；不要删数据 |
| 迁移脚本里写 `USE db` | 换库/测试环境失败 | 库由 JDBC URL 决定 |
| 修改已执行的迁移 | checksum 校验失败 | 新增 V3，不要改 V1/V2 |
| 密码写进 yaml | 提交后泄露 | 用 `${DB_PASSWORD}` + `.env.example` |

## 7. 动手练习（约 30 分钟）

1. 新建一个空库 `java-learn-step01`，把 URL 临时指过去，确认 V1、V2 都会执行。
2. 故意把 `V2` 里的 CHECK 改成非法值，观察启动报错；再改回来。
3. 用自己的话解释：为什么 `baseline-on-migrate` 对老库是“基线”，对新库不是“跳过”？

## 8. 自检清单

- [ ] 能解释 Flyway 的 `V` 版本、checksum、baseline 三个概念。
- [ ] 能说出 `spring-boot-flyway` 和 `flyway-core` 的分工。
- [ ] 数据库密码没有出现在 Git 跟踪的文件里。
- [ ] `flyway_schema_history` 中 V1、V2 的 `success` 都是 1。
