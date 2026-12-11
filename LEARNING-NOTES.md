# 学习记录 · java-learn

> 换机器继续学习时，从这份文档的第 1 节开始看即可。
> 学习路线图（长期计划）在 [docs/learning/README.md](docs/learning/README.md)，本文只记录**当前进度、已掌握结论、待办**。
>
> 最后更新：2026-12-11

---

## 1. 换机器快速恢复（先看这个）

### 1.1 环境要求

| 项 | 要求 | 说明 |
|---|---|---|
| JDK | 21（LTS） | 项目 `java.version=21`，用 17 会编译失败（record/switch 表达式可用，但版本约束在 pom 里） |
| Maven | 3.9+ | 也可以用自带的 `mvnw` |
| 网络 | 能访问 `8.153.144.76:3306` | 数据库在远程，本地不用装 MySQL |
| 编码 | UTF-8 | 否则中文注释和 SQL 会乱码 |

### 1.2 三步启动

```powershell
# 1) 指定 JDK 21（新机器路径以实际安装位置为准）
$env:JAVA_HOME = "C:\Users\<你的用户名>\.jdks\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# 2) 编译（第一次会下依赖，需要网络）
mvn -q compile

# 3) 启动（Flyway 会自动建表/校验，然后 Tomcat 起在 8080）
mvn spring-boot:run
```

> 本机备注：`mvnw.cmd` 曾被杀毒软件拦截重命名，所以习惯直接用系统 `mvn`。
> 新机器如果没装 Maven，先装 3.9+，或修好 `mvnw.cmd` 再用。

### 1.3 起没起来，看这两条

```powershell
# 健康检查（能看到 db 状态）
Invoke-RestMethod http://localhost:8080/actuator/health

# 列表查询（返回分页 JSON 就说明全链路通了）
Invoke-RestMethod "http://localhost:8080/api/orders?page=1&size=10"
```

数据库连接信息在 [application.yaml](src/main/resources/application.yaml)：
- 地址 `8.153.144.76:3306/java_learn`
- 用户名/密码用 `${DB_USERNAME:...}` / `${DB_PASSWORD:...}` 占位，默认值写在 yaml 里
- 换环境时优先用环境变量覆盖，不要改代码

---

## 2. 当前进度

### 2.1 一句话状态

**阶段一（单体夯实）完成约 60%**：CRUD + 状态机 + 乐观锁 + 校验 + 统一异常这条主干已跑通；幂等、日志追踪、鉴权、接口文档、容器化未做。

### 2.2 已完成的 step

| step | 主题 | 落地位置 |
|---|---|---|
| 01 / 10 | Flyway 版本化迁移 | `src/main/resources/db/migration/V1__init_orders.sql` |
| 02 | 完整请求链路 + 统一响应 | Controller → Service → Mapper → MySQL |
| 03 | 创建订单 + 201 + Location | `POST /api/orders` |
| 04 | Bean Validation | `CreateOrderRequest` / `UpdateOrderStatusRequest` |
| 05 | 状态机 + 乐观锁 | `OrderStatus` + `OrderMapper.updateStatus` |
| 07 | 分页 + 稳定错误码 | `searchPage` + `ErrorCode` |
| 08 | 单元测试（部分） | `OrderStatusTest` / `OrderServiceTest` |

### 2.3 未完成的 step

| step | 主题 | 优先级 |
|---|---|---|
| 06 | 创建订单幂等 | 高 |
| 09 | traceId 日志链路 | 高 |
| 08 补充 | MVC 切片测试、集成测试 | 中 |
| 11 | OpenAPI / Swagger | 中 |
| 12 | Spring Security + JWT | 中 |
| 13 | Docker 打包 | 低 |
| 14+ | 微服务拆分与 Spring Cloud（见 step 16~31） | 后续 |

---

## 3. 项目结构与分层

### 3.1 目录

```text
src/main/java/top/zmplay/javalearn/
├── JavaLearnApplication.java      # 启动类（@SpringBootApplication + @MapperScan）
├── common/                        # 全局基础设施，换业务也能直接复用
│   ├── ApiResponse.java           # 统一响应壳 {success, code, data, message}
│   ├── PageResponse.java          # 通用分页壳
│   ├── ErrorCode.java             # 稳定错误码
│   ├── GlobalExceptionHandler.java# 全局异常 → HTTP 状态码
│   └── exception/                 # 3 个业务异常（均 extends RuntimeException）
├── config/
│   └── MybatisPlusConfig.java     # 只注册了分页插件
└── order/                         # 业务代码
    ├── Order.java                 # DO，映射 orders 表
    ├── OrderStatus.java           # 状态机枚举
    ├── OrderMapper.java           # 继承 BaseMapper + 1 个自定义 SQL
    ├── OrderService.java          # 业务规则 + 事务
    ├── OrderController.java       # HTTP 协议层
    └── dto/                       # 对外契约（record）
```

### 3.2 全局配置 vs 业务代码

| 类别 | 文件 | 判断标准 |
|---|---|---|
| 全局基础设施 | `pom.xml`、`application.yaml`、`common/*`、`config/*`、启动类 | 换业务还能直接复制走 |
| 数据库机制（全局）+ 表结构（业务） | `db/migration/V1__init_orders.sql` | Flyway 机制通用，`orders` 表是业务 |
| 纯业务 | `order/*` 全部 | 与订单强绑定 |

**记忆法**：`common/` + `config/` + `pom` + `yaml` 是骨架，`order/` 是血肉。

### 3.3 调用链路

```text
HTTP 请求
  → OrderController          协议层：参数绑定、校验、状态码（不写业务判断）
  → OrderService             业务层：状态机、事务、乐观锁冲突（不碰 HTTP）
  → OrderMapper              持久层：SQL（不含业务判断）
  → MySQL(orders)
        ↑ 异常向上抛，GlobalExceptionHandler 统一翻译成 JSON + 状态码
```

---

## 4. 接口清单

| 方法 | 路径 | 成功状态码 | 说明 |
|---|---|---|---|
| POST | `/api/orders` | 201 + `Location` | 创建订单，唯一用 `ResponseEntity` 的接口 |
| GET | `/api/orders/{id}` | 200 | 按 id 查，不存在 404 |
| GET | `/api/orders` | 200 | 分页列表，支持 `keyword` / `status` 过滤 |
| PATCH | `/api/orders/{id}/status` | 200 | 状态流转，需带 `version` |

### 分页参数（**1-based，注意不是 0**）

| 参数 | 默认 | 约束 |
|---|---|---|
| `page` | 1 | `@Min(1)`，小于 1 返回 400 |
| `size` | 20 | `@Min(1) @Max(100)` |
| `keyword` | 无 | 商品名模糊匹配 |
| `status` | 无 | `CREATED` / `PAID` / `CANCELLED` / `COMPLETED` |

示例：

```text
GET /api/orders?page=2&size=20&keyword=键盘&status=PAID
```

### 状态机

```text
CREATED ──► PAID ──► COMPLETED
   │
   └──────► CANCELLED

CANCELLED、COMPLETED 为终态
```

### 错误码

| code | HTTP | 场景 |
|---|---|---|
| `VALIDATION_FAILED` | 400 | DTO 校验失败 |
| `INVALID_PARAMETER` | 400 | 参数类型错误（如 status 传了非法枚举值） |
| `MALFORMED_REQUEST` | 400 | 请求体 JSON 格式错 |
| `MISSING_PARAMETER` | 400 | 缺少必填查询参数 |
| `NOT_FOUND` | 404 | 路径不存在 |
| `ORDER_NOT_FOUND` | 404 | 订单不存在 |
| `METHOD_NOT_ALLOWED` | 405 | 方法不支持 |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | Content-Type 不支持 |
| `ORDER_STATE_CONFLICT` | 409 | 非法状态流转 |
| `ORDER_VERSION_CONFLICT` | 409 | 乐观锁版本冲突 |
| `INTERNAL_ERROR` | 500 | 兜底 |

---

## 5. 已确认掌握的知识点（结论速查）

> 这些是本次学习中逐个确认过的结论，复习时看结论 + 回忆原因即可。

### 5.1 record 与泛型

- `public static <T> ApiResponse<T> success(T data)` 里的两个 `<T>`：**前一个声明，后一个使用**。
- 静态方法**必须自己声明 `<T>`**，因为静态上下文拿不到类级别的 `T`（会报 `non-static type variable cannot be referenced from a static context`）。
- record 支持三类构造器：紧凑构造器（校验/归一化）、规范构造器、额外构造器（**必须委托 `this(...)`**）。
- 当前 `toResponse` 留在 Service 是**刻意的**：让 DTO 不依赖 DO，拆微服务后依赖方向不会反。

### 5.2 响应格式

- `ResponseEntity<T>` 是**传输层信封**（状态码 + 响应头 + body），`ApiResponse<T>` 才是 body。
- 两者序列化出的 **JSON 完全一样**，不统一只发生在 Java 方法签名层面。
- 只有 `create` 用 `ResponseEntity`，因为它要 **201 + 动态 `Location` 头**；`@ResponseStatus` 只能写死状态码，设不了动态 header。
- 错误响应的状态码由 `GlobalExceptionHandler` 决定，与 Controller 返回类型无关。

### 5.3 事务

- `@Transactional` **默认只回滚 `RuntimeException` 和 `Error`**，受检异常默认提交。
- 本项目 3 个业务异常都 `extends RuntimeException`，所以不加 `rollbackFor` 是正确的。
- `@Transactional` 失效的四种情况：同类自调用、方法非 public、异常被 catch 吞掉、类/方法被 final 修饰。
- `create()` 只有一条 insert，`updateStatus()` 只有一条 update —— **单条 SQL 本身原子**，事务在这里主要保证多语句一致性。

### 5.4 持久层

- `BaseMapper<Order>` 已提供全套 CRUD（`insert` / `selectById` / `selectList` / `selectPage` / `update` / `delete...`），**不需要写实现类**（MyBatis 动态代理）。
- 三类查询的本质区别：

  | 方法 | 条件 | 分页 |
  |---|---|---|
  | `selectById` | 仅主键 | 否 |
  | `selectList(wrapper)` | 任意 | 否 |
  | `selectPage(page, wrapper)` | 任意 | **是** |

- 只有 `updateStatus` 必须自定义 SQL，因为它需要 `WHERE version = ?` 这个**乐观锁条件**，`updateById` 表达不了。
- `@Update` 适合**固定形状**的 SQL；`LambdaQueryWrapper` 适合**条件个数动态**的查询。判断标准：SQL 的"形状"会不会变。
- `LambdaQueryWrapper` 的方法引用（`Order::getProductName`）能在编译期校验字段名。
- `eq(condition, column, value)` 的第一个参数是**开关**；但 Java 会**先求值所有参数**，所以 null 保护必须写在参数里（`status == null ? null : status.name()`），这正是 `status && status.name()` 不能用的原因。
- **类型转换下沉持久层**：枚举 → 数据库字符串只在 `OrderMapper.searchPage` 里做一次，Service 不碰 `status.name()`。

### 5.5 分页

- 对外 `page` 已统一为 **1-based**，和 MyBatis-Plus 的 `Page.current` 一致，**不再需要 `+1`**。
- `Page.offset()` 逻辑是 `current <= 1 ? 0 : (current - 1) * size`。
- 排序必须加唯一键做 tie-breaker（`ORDER BY created_at DESC, id DESC`），否则同秒创建的数据在翻页时可能重复或丢失。
- `size` 必须校验上限，同时防住「一次拉十万条」和「size 传负数绕过分页」。

### 5.6 全局异常

- `GlobalExceptionHandler` **从不被显式调用**，IDE 搜不到引用是正常的。
- 触发链路：Controller/Service `throw` → `DispatcherServlet` 的 `catch` → `processHandlerException` → **`ExceptionHandlerExceptionResolver`** 反射调用。
- 注册机制：`@RestControllerAdvice` 本质是 `@Component`，启动时被扫描成 Bean，Resolver 建立「异常类型 → 方法」映射表。
- 匹配规则：**离异常类型最近的优先**（`ExceptionDepthComparator`），所以具体异常不会被 `Exception` 兜底抢走。
- 这就是 Controller 里一行 try-catch 都没有的原因 —— 正常路径与异常路径彻底分离。

### 5.7 数据库迁移

- Flyway 在 **Tomcat 开始接流量之前**执行，所以「迁移失败 = 服务起不来」。
- **已执行过的 V 脚本不能修改**，会因 checksum 不一致导致启动失败；要改就新建 `V2__xxx.sql`。
- `clean-disabled: true` 是防止误清库的安全开关。

---

## 6. 项目约定（改动代码前先看）

1. **业务异常一律 `extends RuntimeException`** —— 否则 `@Transactional` 默认不回滚。
2. **Controller 不写 try-catch**，异常交给全局处理器。
3. **对外永远返回 DTO，不返回 DO**（`Order` 不直接暴露）。
4. **分页基数只在一个地方约定**：现在全链路 1-based，不要再局部 `+1`。
5. **SQL 形状固定用注解，条件动态用 Wrapper**。
6. **不要把密码写死在代码里**，用 `${ENV_VAR:默认值}`。
7. **改已执行的迁移脚本 = 生产事故**，只能追加新版本。

---

## 7. 下一步计划

### 7.1 建议顺序

| 顺序 | 任务 | 对应 step | 产出 |
|---|---|---|---|
| 1 | 创建订单幂等（`Idempotency-Key` + 唯一索引） | 06 | 重复提交只生成一单 |
| 2 | traceId 日志链路（MDC + 过滤器） | 09 | 每行日志带 traceId |
| 3 | 补测试：MVC 切片 + 集成测试 | 08 | `@WebMvcTest` / `@SpringBootTest` |
| 4 | OpenAPI 文档（springdoc） | 11 | `/swagger-ui.html` 可调试 |
| 5 | Security + JWT | 12 | 未登录 401，角色 403 |
| 6 | Dockerfile | 13 | `docker build` 可运行 |
| 7 | 多模块拆分 | 14 | order / product / inventory 三服务 |
| 8 | Spring Cloud 实战 | 26~31 | Nacos、Feign、Gateway、Sentinel、链路追踪 |

### 7.2 提醒

- **第 7 步之前先把第 1~6 步做完**，否则拆完微服务会发现基础设施还得回头补。
- 拆模块时记得 step 26 的坑：**parent 的 `<dependencies>` 不要放 `spring-boot-starter-web`**，否则网关会被动继承 MVC 而启动失败。

---

## 8. 常用命令速查

```powershell
# 环境
$env:JAVA_HOME = "C:\Users\<用户名>\.jdks\jdk-21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# 编译 / 测试 / 打包
mvn -q compile
mvn -q test
mvn -q package -DskipTests

# 启动
mvn spring-boot:run

# 只看 SQL 日志（application.yaml 里已把本包设为 debug）
# logging.level.top.zmplay.javalearn: debug
```

### 手工验证接口

```powershell
$base = "http://localhost:8080"

# 健康检查
Invoke-RestMethod "$base/actuator/health"

# 创建
Invoke-RestMethod -Method Post -Uri "$base/api/orders" `
  -ContentType 'application/json' `
  -Body '{"productName":"键盘","quantity":2,"totalAmount":199.00}'

# 按 id 查
Invoke-RestMethod "$base/api/orders/1"

# 分页 + 过滤（page 从 1 开始）
Invoke-RestMethod "$base/api/orders?page=1&size=10&keyword=键盘&status=CREATED"

# 改状态（version 必须是上次读到的值）
Invoke-RestMethod -Method Patch -Uri "$base/api/orders/1/status" `
  -ContentType 'application/json' `
  -Body '{"status":"PAID","version":0}'
```

### 用 git-bash / curl 的话

```bash
curl -i -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"productName":"键盘","quantity":2,"totalAmount":199.00}'

curl -i "http://localhost:8080/api/orders?page=1&size=10"
```

---

## 9. 换机器前的检查清单

- [ ] `git status` 确认没有未提交的改动（**建议先提交一次**再换机器）
- [ ] 确认新机器能 `ping` / 连通 `8.153.144.76:3306`
- [ ] 新机器 JDK 版本是 21（`java -version`）
- [ ] 第一次 `mvn compile` 能下载依赖（公司网络可能需要配镜像）
- [ ] 启动后 `/actuator/health` 返回 `UP`
- [ ] 能创建一单并查回来（验证数据库连通 + Flyway 正常）

---

## 10. 变更记录

| 日期 | 内容 |
|---|---|
| 2026-12-11 | 新增 `keyword` 模糊搜索；分页统一为 1-based（去掉 `+1`）；枚举→字符串转换下沉到 `OrderMapper`；同步修正 step-07/11 与 README 的 `page=0` 示例 |
| 2026-12-11 | 初始代码落地：订单 CRUD、状态机、乐观锁、统一响应与异常、Flyway、单元测试 |
