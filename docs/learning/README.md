# Java 学习路线图：Spring Boot + Spring Cloud Alibaba

> 面向「会基础 Java」的开发者，按**市面上公司实际使用的主流技术栈**组织的一条从单体到微服务的学习路径。
> 本文件是权威路线图，若与旧的 step 文档冲突，以本文件为准。

---

## 0. 技术栈决策（为什么要这么选）

| 项 | 选择 | 说明 |
|---|---|---|
| JDK | **21 (LTS)** | 支持虚拟线程；Boot 3.x 官方支持 17~21 |
| Spring Boot | **3.3.x** | 主流公司新项目基线；Spring Cloud Alibaba 完整兼容 |
| Spring Cloud | **2023.0.x** | 与 Boot 3.3 对应 |
| Spring Cloud Alibaba | **2023.0.x** | Nacos / Sentinel / Seata / RocketMQ 全套 |
| ORM | **MyBatis-Plus 3.5.x** | 国内最主流；继承 BaseMapper 减少样板，保留自定义 SQL 讲解 |
| 数据库 | **MySQL 8** | 生产默认 |
| 缓存 | **Redis 7** | 缓存 + 分布式锁 |
| 消息 | **RocketMQ 5** | 国内公司主流（事务消息与 outbox 配合） |
| 服务发现/配置 | **Nacos 2.x** | 注册中心 + 配置中心一体 |
| 熔断/限流 | **Sentinel** | 阿里系标准，比 Resilience4j 更贴合国内生态 |
| 网关 | **Spring Cloud Gateway** | WebFlux 非阻塞，主流 |
| 可观测 | **Micrometer + Prometheus + Grafana + SkyWalking** | 指标 + 日志 + 链路 |

### 为什么放弃旧计划里的 Boot 4.2

旧 step 文档基于 **Spring Boot 4.2 / Spring 7.1**。该版本较新，而 **Spring Cloud Alibaba 的版本兼容矩阵主要覆盖 Boot 3.x**，强行接 Nacos/Sentinel 会出现 `NoSuchMethodError`/自动配置不生效。为了能**真实跑通主流组件**，本项目改为 Boot 3.3.x。

---

## 1. 学习路线总览（6 个阶段）

| 阶段 | 主题 | 对应 step | 状态 |
|---|---|---|---|
| 一 | Spring Boot 单体夯实 | 01~13 | ✅ 本次已落地核心（见 §3） |
| 二 | 微服务拆分与服务间调用 | 14~15 | 计划中 |
| 三 | Spring Cloud Alibaba 真实接入 | 16~19 + 25 | 计划中 |
| 四 | 可靠消息与分布式事务 | 20 + 23 + 24 | 计划中 |
| 五 | 缓存与可观测性 | 21 + 22 | 计划中 |
| 六 | 容器化与部署 | 13 + K8s | 计划中 |

---

## 2. 分阶段学习目标

### 阶段一：单体夯实（step 01~13，先跑通一个"订单服务"）

目标是把一个业务域在**单体**里做扎实，理解分层、数据访问、事务、校验、异常、安全。顺序：

1. **step 01 / 10** — Flyway 数据库迁移：schema 即代码，V/R 脚本、baseline、checksum。
2. **step 02** — 第一条完整链路 `HTTP → Controller → Service → Mapper → MySQL → JSON`，统一响应与异常。
3. **step 03** — 创建订单：POST、201、主键回填、事务。
4. **step 04** — 参数校验：Bean Validation，DTO 校验与业务校验的边界。
5. **step 05** — 状态机 + 乐观锁：`PATCH /status`，version 条件更新，409 语义。
6. **step 06** — 事务边界与创建幂等：`Idempotency-Key` + 数据库唯一约束。
7. **step 07** — 分页 + 稳定错误码：offset 分页、count、`code` 契约。
8. **step 08** — 测试分层：单元 / MVC 切片 / 集成，Testcontainers。
9. **step 09** — 日志 + traceId + Actuator。
10. **step 11** — OpenAPI / Swagger UI。
11. **step 12** — Spring Security + JWT 无状态认证。
12. **step 13** — Docker / Compose。

> 本阶段代码已用 MyBatis-Plus 落地（见 §3），阅读旧 step 时把「原生 MyBatis XML」替换为「MyBatis-Plus BaseMapper + 自定义 SQL」即可。

### 阶段二：拆服务（step 14~15）

- **step 14** — 按业务边界拆 product / inventory / order，**不共享数据库**。
- **step 15** — 服务间 HTTP 调用（RestClient/OpenFeign），处理 404/409/502/超时。

### 阶段三：Spring Cloud Alibaba（step 16~19 + 25）

- **step 16** — Nacos 服务发现（替换旧文档的"本地注册表"）。
- **step 17** — Spring Cloud Gateway（路由 + JWT + 限流 + CORS）。
- **step 18** — Nacos 配置中心（热更新、拉/推模式）。
- **step 19** — Sentinel 熔断/降级/限流（替换 Resilience4j）。
- **step 25** — 一键接入汇总：Nacos + OpenFeign + Sentinel + Gateway 的版本矩阵与配置形态。

### 阶段四：可靠消息与分布式事务（step 20 + 23 + 24）

- **step 20** — Outbox 模式：订单与事件同事务，至少一次投递。
- **step 23** — RocketMQ：把 Outbox 的本地发布器替换为真实 MQ；事务消息、消费幂等。
- **step 24** — Seata：分布式事务（Saga / AT），下单扣库存的一致性补偿。

### 阶段五：缓存与可观测（step 21 + 22）

- **step 21** — 可观测性：Prometheus 指标、结构化日志、链路追踪、Grafana 大盘、告警。
- **step 22** — Redis：缓存穿透/击穿/雪崩、分布式锁、缓存一致性。

### 阶段六：部署（step 13 扩展）

- Docker 多阶段构建、K8s 探针 / 资源限制 / HPA / 滚动发布 / 回滚。

---

## 3. 本次已落地代码（阶段一核心）

已把订单服务跑通在远程 MySQL 上：

```
src/main/java/top/zmplay/javalearn/
├── JavaLearnApplication.java        # 启动类 + @MapperScan
├── common/                          # 统一响应 / 错误码 / 异常处理 / 分页
│   ├── ApiResponse.java
│   ├── ErrorCode.java
│   ├── PageResponse.java
│   ├── GlobalExceptionHandler.java
│   └── exception/                   # 订单领域异常
├── config/MybatisPlusConfig.java    # 分页插件
└── order/                           # 订单领域
    ├── Order.java / OrderStatus.java / OrderMapper.java
    ├── OrderService.java / OrderController.java
    └── dto/                         # Create/Update/Response DTO

src/main/resources/
├── application.yaml                 # 远程库 + Flyway + MyBatis-Plus
└── db/migration/V1__init_orders.sql # 订单表（审计字段 + 乐观锁 + CHECK + 索引）
```

已实现并验证的能力：创建、按 id 查询、分页列表、状态机流转、乐观锁版本冲突（409）、参数校验（400）、统一错误码、404/405/409 语义。

### 如何运行

```powershell
# 1. 指定 JDK 21（本机 JDK 8 在 PATH 上，需显式切换）
$env:JAVA_HOME = "C:\Users\zm\.jdks\jdk-21.0.13.1+2"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# 2. 构建（本机 mvnw 下载 Maven 时会被杀软拦截重命名，直接用已下好的 Maven）
$mvn = "C:\Users\zm\.m2\wrapper\dists\apache-maven-3.10.2-bin\52rb6p36hsf7shr1q6d1tp6eph\apache-maven-3.10.2\bin\mvn.cmd"
& $mvn test          # 跑单元测试 + 上下文冒烟（会连远程库并执行 Flyway）
& $mvn spring-boot:run
```

数据库：`8.153.144.76:3306/java_learn`（用户 root）。密码末尾含 `.`，已通过 `${DB_PASSWORD:...}` 默认值配置，可用环境变量 `DB_PASSWORD` 覆盖。

> 安全提醒：学习阶段把密码作为默认值写进了 `application.yaml` 方便跑通；**正式项目不要提交真实密码**，改由环境变量/配置中心注入。

接口自测（Windows 下用 `curl.exe --data-binary @file` 避免 PowerShell 吞引号）：

```powershell
$base = "http://localhost:8080"
curl.exe -s "$base/actuator/health"
curl.exe -s -X POST "$base/api/orders" -H "Content-Type: application/json" --data-binary '{"productName":"keyboard","quantity":2,"totalAmount":199.00}'
curl.exe -s "$base/api/orders/1"
curl.exe -s "$base/api/orders?page=0&size=5"
curl.exe -s -X PATCH "$base/api/orders/1/status" -H "Content-Type: application/json" --data-binary '{"status":"PAID","version":0}'
```

---

## 4. 旧 step 文档的修正点（阅读时注意）

1. **版本**：旧文档写的 `Boot 4.2 / Spring 7.1`、`spring-boot-flyway`、`@MockitoBean` 等 Boot 4 专属表述已废弃，以本 README 的 Boot 3.3.x 为准（对应关系：`spring-boot-starter-web`、`flyway-core`、`@MockBean`）。
2. **包名**：旧文档用 `com.example.orderservice` 举例，实际代码为 `top.zmplay.javalearn`。
3. **ORM**：旧文档用原生 MyBatis XML，实际用 MyBatis-Plus（BaseMapper + 分页插件），乐观锁更新仍保留自定义 SQL 讲解。
4. **Spring Cloud**：旧文档 step 16~19 用「本地注册表 / MVC 网关 / 本地配置中心 / Resilience4j」模拟，正式学习以 step 25 的真实 SCA 组件（Nacos / Gateway / Nacos Config / Sentinel）为准。
5. **JDK**：旧文档个别写 17，实际统一 21（虚拟线程）。

---

## 5. 中间件环境

推荐用项目根目录的 [docker-compose.yml](../../docker-compose.yml) 一键启动（`docker compose up -d`），覆盖 Nacos / Redis / Sentinel / RocketMQ / Seata。RocketMQ、Seata 这类组件二进制安装非常繁琐，Docker 最省事。

若坚持不用 Docker，用二进制安装：

| 组件 | 本机安装方式 |
|---|---|
| Nacos 2.x | 下载 zip，`startup.cmd -m standalone`（端口 8848 / 9848） |
| Sentinel | 下载 `sentinel-dashboard.jar`，`java -jar`（默认 8080，可改） |
| RocketMQ | 下载二进制包，启动 NameServer + Broker |
| Redis | 官方 Windows 版 / WSL / Memurai |
| Seata | 下载 server 包，配 MySQL 存储 |
| Prometheus / Grafana | 下载二进制，配置 `management.endpoints` 暴露 metrics |

> 中间件只需在学到对应 step 时再装；阶段一（单体）不需要它们。
