# Step 18：配置中心（热更新与拉模式）

> 目标：把“限流阈值”从网关的本地 `application.yaml` 挪到 `config-service:8083`。修改配置后，网关不重启，最多 3 秒生效。

## 1. 为什么需要配置中心

配置写死在每个服务的 `application.yaml` 里，会遇到：

- 改一个限流阈值，要改代码、重新构建、滚动发布；
- 5 个服务各有一份 JWT 过期时间，改漏一个就出现“刚登录就过期”；
- 测试/预发/生产配置散落，容易把生产密码提交进 Git；
- 出故障时想临时关掉某个功能，只能发版。

配置中心把“配置”变成独立的运行时资源：

```text
config-service（或 Nacos/Apollo）
        ▲ 读取/监听
        │
gateway-service / order-service / ...
```

配置中心不是“远程 YAML 仓库”这么简单，它还要解决：权限、审计、灰度、回滚、加密、命名空间隔离、客户端缓存与故障降级。

## 2. 本地实现

`config-service` 是最小实现：

| 接口 | 作用 |
|---|---|
| `GET /api/config/{application}` | 列出某应用全部配置 |
| `GET /api/config/{application}/{key}` | 读单个配置，缺失 404 |
| `PUT /api/config/{application}/{key}` | 写配置，返回旧值 `previous` |

默认数据：

```text
gateway / rate-limit.requests-per-second = 20
order   / cancel-enabled               = true
```

存储用 `ConcurrentHashMap`，**重启丢失**。教学重点是“客户端如何刷新”，不是持久化；生产用 Nacos 的 MySQL 存储 + 集群。

## 3. 客户端：拉模式

`RateLimitConfigClient` 每 3 秒拉一次：

```java
@Scheduled(fixedDelayString = "${app.gateway.config-refresh-ms:3000}")
public void refresh() {
    ConfigEnvelope envelope = restClient.get()
            .uri("/api/config/{application}/{key}", "gateway", "rate-limit.requests-per-second")
            .retrieve()
            .body(ConfigEnvelope.class);
    int value = Integer.parseInt(envelope.data().value());
    filter.setRequestsPerSecond(value);
}
```

启动时也主动拉一次：

```java
@EventListener(ApplicationReadyEvent.class)
public void initialRefresh() {
    refresh();
}
```

`GatewayRateLimitFilter` 的阈值从 `final int` 改成 `volatile int`：

```java
private volatile int requestsPerSecond;

public void setRequestsPerSecond(int requestsPerSecond) {
    if (requestsPerSecond <= 0) {
        throw new IllegalArgumentException("requests-per-second 必须大于 0");
    }
    this.requestsPerSecond = requestsPerSecond;
}
```

为什么用 `volatile`：配置线程写、请求线程读，必须保证可见性；这里只有一个 int，不需要锁。

## 4. 拉模式 vs 推模式

| | 拉（轮询） | 推（长轮询/WebSocket） |
|---|---|---|
| 实现 | 简单，定时 GET | 客户端与服务端保持连接 |
| 实时性 | 取决于间隔 | 秒级/毫秒级 |
| 服务端压力 | 客户端越多，QPS 越高 | 连接多，但无空轮询 |
| 故障 | 失败保留旧值 | 断线重连、本地快照 |

Nacos Config 实际是“长轮询 + 本地缓存 + 推送”组合：客户端发起长轮询，配置变更时服务端立即返回，客户端再拉全量。它比纯轮询实时，又比 WebSocket 简单。

生产建议：**推 + 定时兜底**。不能只依赖推送，否则服务端事件丢失后客户端永远不更新。

## 5. 配置中心挂了怎么办

这是配置中心最重要的设计点：

```text
配置中心不可用
  ├─ 启动阶段：用本地 application.yaml 默认值启动（或失败，看业务）
  └─ 运行阶段：保留最后一次成功值，继续服务
```

`RateLimitConfigClient` 捕获 `RestClientException` 后只打 debug，不抛出：

```java
catch (RestClientException ex) {
    log.debug("config-service unavailable, keep rate limit {}", filter.requestsPerSecond());
}
```

如果配置中心一挂，网关就拒绝所有请求，那是把“配置依赖”做成了“单点故障”。配置读取必须 **fail-open**（保留旧值），配置写入才需要强一致。

## 6. 热更新的边界

不是所有配置都能热更新：

| 能热更新 | 不能/谨慎 |
|---|---|
| 限流阈值、开关、超时 | 数据库 URL、端口 |
| 日志级别 | Bean 定义、依赖版本 |
| 业务规则参数 | 需要重建连接池的配置 |

Spring 里用 `@RefreshScope` 可以让 Bean 重建，但**重建有成本**：连接池、线程池、HTTP 客户端会被销毁重建，正在处理的请求可能失败。生产更常用“配置对象 + 原子替换”，而不是无脑 `@RefreshScope`。

本项目限流阈值就是“原子替换一个 int”，没有重建 Bean，所以安全。

## 7. 安全

配置中心能改限流、开关，等于半个控制面，必须保护：

- 不通过公网网关暴露 `config-service`；它是内网服务。
- 写接口要鉴权 + 审计（谁在什么时候把 20 改成 2）。
- 生产配置加密：数据库密码、JWT secret 不应明文存储。
- 按环境/应用隔离 namespace/group，避免测试配置覆盖生产。
- 配置变更走审批/灰度，不要直接 `PUT` 生产。

本项目 `config-service` 没有加认证，是为了本地演示；`docs` 明确标注它是内网服务。生产至少加 mTLS/网关内网鉴权/Spring Security。

## 8. Nacos Config 对照

Nacos 的配置模型：

```text
namespace（环境隔离）
  └─ group（业务/团队）
       └─ dataId（application.yaml / order-service.yaml）
            └─ content（YAML/Properties）
```

Spring Boot 3/4 接入形态（版本需按兼容矩阵选择）：

```yaml
spring:
  config:
    import: optional:nacos:order-service.yaml?group=DEFAULT_GROUP&refreshEnabled=true
  cloud:
    nacos:
      config:
        server-addr: ${NACOS_ADDR:localhost:8848}
        namespace: ${NACOS_NAMESPACE:public}
```

Java 里：

```java
@RefreshScope
@ConfigurationProperties(prefix = "order.feature")
public class OrderFeatureProperties {
    private boolean cancelEnabled = true;
}
```

Nacos 控制台改完，`@RefreshScope` Bean 下一次被访问时重建。注意：`@RefreshScope` 不是“所有字段自动更新”，普通 `@Value` 字段也需要 Bean 重建；`@ConfigurationProperties` + `@RefreshScope` 组合更稳。

## 9. 本地验证

启动：

```powershell
cd config-service; mvn spring-boot:run          # 8083
cd order-service;  $env:DB_PASSWORD='123456'; .\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=18085"
cd gateway-service; mvn spring-boot:run         # 8080
```

读默认值：

```powershell
curl.exe -s http://localhost:8083/api/config/gateway/rate-limit.requests-per-second
# {"success":true,"code":"OK","data":{...,"value":"20"},...}
```

把阈值改成 2，等 4 秒，然后连续请求：

```powershell
curl.exe -s -X PUT http://localhost:8083/api/config/gateway/rate-limit.requests-per-second `
  -H "Content-Type: application/json" --data-binary '{"value":"2"}'
Start-Sleep -Seconds 5
```

已实测（带合法 JWT 访问不存在的路由，绕开业务逻辑，只看限流）：

```text
CODES=HTTP=404,HTTP=404,HTTP=429
```

前两个请求通过认证/限流后由路由返回 404，第三个被限流 429。说明配置从 20 改成 2 后，**网关没有重启**就生效了。

网关日志：

```text
rate limit refreshed from config-service: 2 req/s
```

再改回 20，日志出现 `20 req/s`。

## 10. 常见坑

1. **配置中心挂了就启动失败**：没有本地默认值/快照，整个集群起不来。
2. **轮询间隔太短**：100 个实例每 1 秒拉一次，配置中心 QPS 爆炸；按变更频率设 5–30 秒。
3. **没有版本/审计**：谁把生产限流从 1000 改成 1，无法追责。
4. **把 secret 明文放配置中心**：配置中心权限比代码仓库大，泄露后果更严重。
5. **`@RefreshScope` 滥用**：连接池反复重建，抖动比配置错误更致命。
6. **推模式没有兜底轮询**：一次推送丢失，实例永远用旧配置。
7. **配置键没有命名规范**：`timeout`、`timeOut`、`order.timeout` 混用，改错不报错。
8. **测试环境连生产 namespace**：低级但常见，靠网络隔离 + 命名规范双保险。

## 11. 练习

1. 给 `config-service` 加版本号/更新时间，`PUT` 返回 `version`，支持“按版本回滚”。
2. 把订单的 `cancel-enabled` 接到取消接口：关闭时返回 403/409。
3. 用 Nacos 跑一遍同样的“改限流不重启”，比较推/拉的生效时间。
4. 给配置读取加本地文件快照：配置中心不可用时从磁盘恢复最后一次值。
5. 设计配置变更审计表：application/key/old/new/operator/time。

## 12. 自检

- 能解释配置中心与 `application.yaml` 的分工；
- 知道拉模式和推模式各自的优缺点；
- 能说出配置中心故障时的 fail-open 策略；
- 知道哪些配置不能热更新；
- 能解释 `volatile` 在这里的作用；
- 能画出 Nacos 的 namespace/group/dataId 模型。
