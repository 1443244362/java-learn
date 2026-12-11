# Step 29：Nacos 配置中心实战

> 目标：把 step 18 的本地 `config-service` 换成 Nacos，掌握 dataId/group/namespace 模型、`spring.config.import` 接入、动态刷新与故障降级。
>
> 说明：本步需要 Nacos 2.3.x（`startup.cmd -m standalone`，端口 8848 / 9848）。

---

## 1. 本地实现的问题

step 18 的 `config-service` 用 `ConcurrentHashMap` 存配置，重启就丢，没有权限、没有版本、没有集群。它能讲清「客户端如何刷新配置」，但不能上生产。

Nacos 把配置中心做实了：持久化、版本、灰度、监听推送、命名空间隔离。

## 2. 依赖与导入

```xml
<dependency>
    <groupId>com.alibaba.cloud</groupId>
    <artifactId>spring-cloud-starter-alibaba-nacos-config</artifactId>
</dependency>
<!-- Boot 3 必需，否则 spring.config.import 不生效 -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-bootstrap</artifactId>
    <optional>true</optional>
</dependency>
```

Boot 2.4 之后 `bootstrap.yaml` 默认禁用，**Nacos 配置改由 `spring.config.import` 导入**：

```yaml
spring:
  application:
    name: order-service
  cloud:
    nacos:
      config:
        server-addr: ${NACOS_ADDR:localhost:8848}
        namespace: ${NACOS_NAMESPACE:public}
        group: DEFAULT_GROUP
        file-extension: yaml
  config:
    import:
      - optional:nacos:order-service.yaml
      - optional:nacos:common.yaml
```

**`optional:` 前缀很关键**：表示「拉不到也能启动」。不加的话，Nacos 不可用时服务直接启动失败——这是把配置中心变成单点故障。

## 3. 三个层级：namespace / group / dataId

```text
namespace（环境隔离：dev / test / prod）
  └─ group（团队/业务分组：ORDER_GROUP）
       └─ dataId（配置文件名：order-service.yaml）
            └─ content（YAML 内容）
```

| 层级 | 用途 | 示例 |
|---|---|---|
| namespace | **环境隔离**，最强隔离 | `dev` / `test` / `prod` |
| group | 团队或业务线 | `ORDER_GROUP` / `PAY_GROUP` |
| dataId | 单个服务的配置文件 | `order-service.yaml` |

**最容易出的事故**：测试环境的实例连了生产 namespace，把生产配置改了。靠两件事防：namespace ID 写死在 CI 的环境变量里 + Nacos 侧开权限（不同 namespace 给不同账号）。

## 4. 配置的组织方式

| 方式 | 写法 | 适用 |
|---|---|---|
| 独享 | `nacos:order-service.yaml` | 单个服务自己的配置 |
| 共享 | `nacos:common.yaml` | 多个服务共用（日志格式、JWT 密钥） |
| 扩展 | `spring.cloud.nacos.config.extension-configs` | 按优先级叠加 |

优先级（高 → 低）：`order-service-prod.yaml` > `order-service.yaml` > `common.yaml` > 本地 `application.yaml`。

利用这个顺序，可以把「所有环境一样」的放 `common.yaml`，「只有生产不同」的放 `order-service-prod.yaml`。

## 5. 动态刷新：两种姿势

### 5.1 `@RefreshScope`

```java
@RefreshScope
@ConfigurationProperties(prefix = "order.feature")
public class OrderFeatureProperties {
    private boolean cancelEnabled = true;
    private int pageSizeLimit = 100;
}
```

Nacos 改完配置后，Bean 在**下一次被访问时**重建。

### 5.2 原子替换（推荐）

```java
@Component
public class RateLimitHolder {

    private volatile int requestsPerSecond = 20;

    @EventListener
    public void onRefresh(RefreshEvent event) {
        this.requestsPerSecond = properties.getRateLimit();
    }
}
```

区别：

| | `@RefreshScope` | 原子替换 |
|---|---|---|
| 原理 | 销毁重建 Bean | 只换字段值 |
| 成本 | 高（连接池/线程池重建） | 极低 |
| 风险 | 重建期间请求可能失败 | 无 |
| 适用 | 简单配置 Bean | 限流阈值、开关 |

**连接池配置不要用 `@RefreshScope`**：重建 Hikari 会导致正在跑的 SQL 全部失败。

## 6. 哪些配置能热更新

| 能 | 不能 / 谨慎 |
|---|---|
| 限流阈值、功能开关 | 数据库 URL、端口 |
| 日志级别 | 连接池大小（重建成本高） |
| 业务规则参数 | Bean 定义、依赖版本 |
| 超时时间（客户端级） | JWT secret（需同步所有实例） |

判断标准：**改了之后需不需要重建资源**。需要重建的，走发布流程，不要热更。

## 7. 故障降级：fail-open

生产必须回答：Nacos 挂了会怎样？

```text
启动阶段：optional:nacos 拉不到 → 用本地 application.yaml 默认值启动
运行阶段：长轮询断开 → 保留最后一次成功配置，继续服务
```

Nacos 客户端本身有**本地快照**（`~/nacos/config/`），重启时会先用快照。这是它比手写配置中心强的地方。

**读配置 fail-open，写配置强一致**——这个原则和 step 18 一样。

## 8. 安全：别把密码明文放进去

| 做法 | 说明 |
|---|---|
| 敏感配置加密 | Jasypt 或 Nacos 加密插件，`ENC(xxx)` 形式 |
| 权限控制 | Nacos 开鉴权，namespace 级授权 |
| 审计 | 谁在什么时候改了哪个 dataId |
| 隔离 | 配置中心不暴露公网，只在内网 |

常见错误：把 MySQL 密码、JWT secret 明文写在 `order-service.yaml` 里，而 Nacos 控制台所有开发都能看。

## 9. 灰度与回滚

Nacos 支持配置的**历史版本**与**回滚**，这在故障时非常有用：

- 控制台「历史版本」可以一键回滚；
- 结合 `@RefreshScope`（或原子替换），回滚后秒级生效；
- 生产建议变更走「灰度 namespace → 小流量验证 → 全量」的流程。

## 10. 常见坑

1. **没加 `optional:`**：Nacos 宕机导致所有服务起不来。
2. **用 `bootstrap.yaml`**：Boot 3 下不加载，配置静默不生效。
3. **漏 `spring-cloud-starter-bootstrap`**：`spring.config.import` 解析失败。
4. **dataId 写错**（少了扩展名 `.yaml`）：拉不到但也不报错（因为 optional）。
5. **测试实例连生产 namespace**：真实事故来源。
6. **`@RefreshScope` 用在连接池上**：刷新瞬间大量 SQL 失败。
7. **配置项没有命名规范**：`timeout` / `timeOut` / `order.timeout` 混用。
8. **多实例刷新不同步**：一台刷新成功、另一台长轮询断了，需要监控 + 兜底轮询。

## 11. 练习

1. 在 Nacos 建 `order-service.yaml`，放一个 `order.feature.cancel-enabled`，用 `@ConfigurationProperties` 读取并接到取消接口。
2. 改成 `@RefreshScope` + `@ConfigurationProperties`，在控制台改值，不重启验证生效。
3. 把 `common.yaml` 做成共享配置，两个服务同时引用。
4. 停掉 Nacos，重启 order-service，验证 `optional:` + 本地快照能让它起来。
5. 对比 step 18 的本地 `config-service`，写一页差异清单。

## 12. 自检

- 能说出 namespace / group / dataId 各自解决什么；
- 知道 Boot 3 为什么不用 `bootstrap.yaml`；
- 能解释 `optional:` 的作用；
- 知道哪些配置不能热更新；
- 能说出 `@RefreshScope` 的代价；
- 能描述 Nacos 挂掉时启动和运行两种场景的行为。
