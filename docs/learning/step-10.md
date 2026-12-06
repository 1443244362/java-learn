# Step 10：Flyway 迁移与校验

> 目标：数据库结构变化有版本、有记录、可重复执行；不再靠手工执行 `schema.sql`，也不靠“我记得加过这个字段”。

## 1. 为什么需要迁移工具

手工改库的问题：

- 开发、测试、生产三套库结构不一致；
- 不知道某个字段是哪次改的；
- 新同事拉代码后不知道要执行哪些 SQL；
- 回滚时只能靠记忆；
- 迁移脚本被改过，没人发现。

Flyway 的做法：把每个结构变更写成一个带版本号的 SQL 文件，执行后记录到 `flyway_schema_history`，启动时自动检查、自动执行未应用的迁移。

## 2. 命名规则

```text
db/migration/
├── V1__init.sql
├── V2__add_order_audit_and_constraints.sql
├── V3__add_order_idempotency.sql
└── R__order_status_summary.sql
```

- `V<version>__<description>.sql`：版本化迁移，只执行一次；
- `R__<description>.sql`：可重复迁移，校验和变化时重新执行；
- 版本号建议连续（V1、V2、V3），不要用时间戳混排；
- 文件名一旦执行过就**不要改**，否则 checksum 校验失败。

## 3. 版本化 vs 可重复

| 类型 | 适用 | 执行时机 |
|---|---|---|
| `V` | 建表、加列、加索引、数据修复 | 每个版本一次 |
| `R` | 视图、存储过程、函数、权限 | 每次校验和变化 |
| `U` | 回滚（Flyway Teams 才原生支持） | 手动/商业版 |
| `B` | baseline | 接管已有库 |

本步新增 `R__order_status_summary.sql`：

```sql
CREATE OR REPLACE VIEW order_status_summary AS
SELECT status,
       COUNT(*)          AS order_count,
       SUM(total_amount) AS total_amount
FROM orders
GROUP BY status;
```

视图不是“一次性结构”，它的定义应该始终等于仓库里的最新版本，所以用 `R`。

## 4. 校验和（checksum）

Flyway 会记录每个已执行脚本的 checksum。有人改了 `V2` 文件，启动时就会报：

```text
Validate failed: Migration checksum mismatch for migration version 2
```

正确处理：

- 没上生产的脚本：改完后 `flyway repair` 或重建本地库；
- 已上生产的脚本：**不要改**，新增 `V4` 修正；
- 永远不要为了“让校验通过”去改历史表。

常用命令：

```powershell
.\mvnw.cmd flyway:validate
.\mvnw.cmd flyway:info
.\mvnw.cmd flyway:repair
```

`repair` 只修历史表（checksum、失败记录），不会回滚已执行 SQL。

## 5. baseline：接管已有库

本项目本地库先有 `orders` 表，后有 Flyway。直接跑 `V1__init.sql` 会“表已存在”失败。

```yaml
spring:
  flyway:
    baseline-on-migrate: true
    baseline-version: 1
```

Flyway 发现非空库且没有历史表时：

1. 写入一条 `<< Flyway Baseline >>`，version=1；
2. 认为 V1 已应用；
3. 从 V2 开始执行。

baseline 只适合“已有库第一次接入 Flyway”。新库不要开，否则 V1 被跳过，表永远建不出来。

## 6. 生产安全

```yaml
spring:
  flyway:
    clean-disabled: true
```

`flyway clean` 会删除整个 schema。生产必须禁用，防止误操作。

其他约定：

- 迁移脚本随代码 review；
- 大表加索引/加列用 online DDL 或 expand-contract；
- 破坏性变更分两次发布：先加新列并双写，再删旧列；
- 迁移失败要告警，不能“服务起来了但表结构是旧的”。

## 7. expand-contract（零停机变更）

要改列名 `product_name -> product_title`，不要一条 `ALTER TABLE ... RENAME` 直接上：

```text
第 1 次发布：
  ADD COLUMN product_title
  代码双写 product_name + product_title
  读仍用 product_name

第 2 次发布：
  数据回填 product_title
  读切到 product_title
  停写 product_name

第 3 次发布：
  DROP COLUMN product_name
```

每一步都可回滚，不会出现“旧代码读不到新列”。

## 8. 本步实际结果

`flyway_schema_history`：

```text
1  BASELINE  << Flyway Baseline >>
2  SQL       add order audit and constraints
3  SQL       add order idempotency
4  SQL       order status summary        (repeatable, version=NULL)
```

视图查询：

```text
status   order_count  total_amount
CREATED  2            20.90
PAID     1             9.90
```

## 9. 改动地图

```text
resources/db/migration/R__order_status_summary.sql   # 新增可重复迁移
resources/application.yaml                           # clean-disabled
```

## 10. 常见坑

| 坑 | 说明 |
|---|---|
| 改已执行的 V 脚本 | checksum 校验失败，生产事故 |
| 用 `baseline-on-migrate` 建新库 | V1 被跳过，表缺失 |
| 把视图写成 V 脚本 | 定义更新要新增版本，容易漏 |
| 生产开 clean | 一条命令删库 |
| 迁移里做大批量 DML | 锁表、长事务、启动超时 |
| 回滚靠删表重建 | 数据丢失，不可接受 |
| 多个服务共用一个库却各自迁移 | 版本冲突，必须拆库或统一迁移 |

## 11. 动手练习（约 30 分钟）

1. 新增 `V4__add_orders_remark.sql`，给订单加 `remark`，并让实体/DTO 透出。
2. 故意改一个已执行的 V 脚本，观察 `flyway:validate` 报错，再用 `repair` 修复。
3. 设计一个“订单表加非空列”的零停机迁移方案。

## 12. 自检清单

- [ ] 能区分 V/R/U/B 四类迁移。
- [ ] 知道 checksum mismatch 的正确处理方式。
- [ ] 能解释 baseline 的风险。
- [ ] 知道 expand-contract 的三次发布。
- [ ] 知道生产为什么必须 `clean-disabled`。
