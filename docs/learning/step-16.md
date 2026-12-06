# Step 16：服务发现（本地注册表 + Nacos 迁移）

> 目标：把 step 15 写死的 `http://localhost:8081` 换成“按服务名找实例”，理解注册中心的注册、发现、健康检查、负载均衡，以及本地没有 Nacos 时怎么保持项目可运行。

## 1. 写死地址的问题

step 15 的配置：

```yaml
app:
  discovery:
    services:
      product-service:
        - http://localhost:8081
```

即使只有一个实例，也已经把“地址”写进了部署配置：

- 换机器、换端口、扩容到 3 个实例，都要改配置并重启；
- 实例挂了，调用方不知道，仍然往上打；
- 多环境（dev/test/prod）要维护多套地址；
- 灰度/机房亲和/权重，无法表达。

服务发现把“地址”从代码/配置里拿出来，交给注册中心：

```text
product-service 启动 ──注册──> 注册中心 <──订阅── order-service
                                      │
                                      └── 返回健康实例列表
order-service ──按负载均衡选一个──> http://10.0.0.7:8081
```

## 2. 本步实现：本地注册表

文件：

| 文件 | 作用 |
|---|---|
| `discovery/ServiceInstance.java` | `serviceId + uri`，最小实例模型 |
| `discovery/ServiceRegistry.java` | `ServiceInstance pick(String serviceId)` |
| `discovery/DiscoveryProperties.java` | 绑定 `app.discovery.services` |
| `discovery/LocalServiceRegistry.java` | 从配置读实例，轮询选择 |
| `discovery/ServiceRegistryConfig.java` | 注册 `ServiceRegistry` Bean |
| `integration/ServiceRestClientFactory.java` | 每次调用按服务名创建 `RestClient` |
| `integration/ProductClient.java` / `InventoryClient.java` | 改为依赖工厂，不再注入写死 base URL 的客户端 |

核心逻辑：

```java
public ServiceInstance pick(String serviceId) {
    List<ServiceInstance> list = instances.get(serviceId);
    if (list == null || list.isEmpty()) {
        throw new IllegalArgumentException("未注册服务：" + serviceId);
    }
    int index = Math.floorMod(
            counters.computeIfAbsent(serviceId, key -> new AtomicInteger()).getAndIncrement(),
            list.size());
    return list.get(index);
}
```

`AtomicInteger` 保证并发下轮询计数安全；`Math.floorMod` 防止 `int` 溢出后出现负索引。多实例配置：

```yaml
app:
  discovery:
    services:
      product-service:
        - "${PRODUCT_SERVICE_URL:http://localhost:8081}"
        - "http://localhost:8083"
      inventory-service:
        - "${INVENTORY_SERVICE_URL:http://localhost:8082}"
```

同一个服务写两个地址，调用会按 a → b → a 轮询。当前每次远程调用都新建 `RestClient`，是为了让轮询立即生效；生产应复用连接池，并对实例列表做缓存和健康检查。

## 3. 验证

单元测试 `LocalServiceRegistryTest`：

- 两个实例按 a、b、a 轮询；
- 未知服务抛 `IllegalArgumentException`；
- 空实例列表在启动时快速失败；
- `serviceId` 正确保留。

```powershell
cd order-service
$env:DB_PASSWORD='123456'
.\mvnw.cmd -q test
```

实机验证（product 8081、inventory 8082、order 18085）：

```text
POST /api/auth/login            -> 200
POST /api/orders                -> 201, id=1028
GET  /api/orders/1028/detail    -> 200, productResolved=true
POST /api/orders/1028/reserve-stock -> 200, productId=1, available=9, reserved=1
```

日志里能看到解析结果：

```text
DEBUG ... ServiceRestClientFactory - resolved product-service -> http://localhost:8081
DEBUG ... ServiceRestClientFactory - resolved inventory-service -> http://localhost:8082
```

## 4. 从本地注册表迁移到 Nacos

### 4.1 Nacos 的核心概念

| 概念 | 含义 | 本项目映射 |
|---|---|---|
| namespace | 环境/租户隔离，默认 `public` | dev/test/prod 各一个 |
| group | 同一 namespace 内的业务分组 | `ORDER_GROUP` / `DEFAULT_GROUP` |
| service | 服务名 | `order-service`、`product-service` |
| cluster | 同服务的机房/可用区分组 | `SHANGHAI`、`BEIJING` |
| instance | 具体 `ip:port`，带权重、metadata、健康状态 | 8081/8082 进程 |
| ephemeral | 临时实例，客户端心跳，掉线自动摘除 | 大多数微服务 |

Nacos 2.x 默认端口：`8848` HTTP/OpenAPI，`9848` gRPC（客户端长连接）；容器要同时暴露这两个端口。Nacos 3.x 的控制台端口有调整，以官方文档为准。

### 4.2 生产配置形态（示例，不在本仓库构建）

```yaml
spring:
  application:
    name: order-service
  cloud:
    nacos:
      discovery:
        server-addr: ${NACOS_ADDR:localhost:8848}
        namespace: ${NACOS_NAMESPACE:public}
        group: ORDER_GROUP
        username: ${NACOS_USERNAME:nacos}
        password: ${NACOS_PASSWORD:nacos}
```

```yaml
# 配置中心：启动时导入，支持热更新
spring:
  config:
    import: optional:nacos:order-service.yaml?group=ORDER_GROUP
```

对应依赖（生产项目由公司 BOM 统一管理版本）：

```xml
<dependency>
  <groupId>com.alibaba.cloud</groupId>
  <artifactId>spring-cloud-starter-alibaba-nacos-discovery</artifactId>
</dependency>
<dependency>
  <groupId>com.alibaba.cloud</groupId>
  <artifactId>spring-cloud-starter-alibaba-nacos-config</artifactId>
</dependency>
```

### 4.3 为什么本仓库没有直接加 Nacos 依赖

当前项目是 **Spring Boot 4.2 / Spring 7.1**。Spring Cloud Alibaba 的版本兼容矩阵主要覆盖 Spring Boot 3.x（例如 2023.0.x 对应 Boot 3.2，2025.0.x 对应 Boot 3.5），对 Boot 4.x 的支持要等官方发布。强行加一个不兼容的 starter，典型结果是：

```text
NoSuchMethodError / NoClassDefFoundError
ClassNotFoundException: org.springframework.boot.context.properties.ConfigurationProperties
```

或者自动配置根本不生效。为了保持“每一步都能编译、能跑、能验证”，本步用本地注册表实现同样的抽象；真实公司项目若用 Boot 3.x + Nacos，只需把 `ServiceRegistry` 的实现换成 Nacos `DiscoveryClient`，调用方代码不变。

### 4.4 迁移时的代码形态

```java
@Component
public class NacosServiceRegistry implements ServiceRegistry {

    private final DiscoveryClient discoveryClient;

    public NacosServiceRegistry(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
    }

    @Override
    public ServiceInstance pick(String serviceId) {
        List<ServiceInstance> instances = discoveryClient.getInstances(serviceId);
        if (instances.isEmpty()) {
            throw new IllegalStateException("没有可用实例：" + serviceId);
        }
        ServiceInstance instance = instances.get(ThreadLocalRandom.current().nextInt(instances.size()));
        return new ServiceInstance(serviceId, instance.getUri());
    }
}
```

注意 `DiscoveryClient` 的 `ServiceInstance` 是 Spring Cloud 的类型，和本项目的 record 同名，迁移时要显式写包名或做转换。

## 5. 注册中心不是银弹

1. **注册中心自己挂了**：调用方要有本地缓存，不能每次请求都同步查注册中心；Nacos 客户端会缓存并订阅推送。
2. **实例“假健康”**：心跳在但接口 500，注册中心仍认为健康；需要业务健康检查、熔断、主动摘除。
3. **下线风暴**：批量重启时实例同时摘除，剩余实例被打爆；要滚动发布、优雅停机、预热。
4. **跨机房延迟**：就近访问、cluster 亲和、权重，不是“随机选一个”就够。
5. **配置热更新不是免费的**：刷新作用域、线程安全、连接池重建、灰度回滚都要设计。
6. **命名空间/分组混用**：测试实例注册到生产 namespace，是真实事故来源；用权限和 CI 校验隔离。

## 6. 练习

1. 给 `LocalServiceRegistry` 加权重：配置 `http://a:8081#3` 表示权重 3，按权重轮询。
2. 加一个“实例健康检查”定时任务，连续失败 3 次从列表摘除，恢复后加回。
3. 用两个 inventory 实例（8082/8083）验证轮询；杀掉一个，观察调用失败并讨论如何自动摘除。
4. 把 `ServiceRegistry` 换成 Nacos 实现（用 Boot 3.x 分支或单独 demo），对比本地实现的差异。
5. 写一页 ADR：Nacos vs Eureka vs Consul，为什么国内公司常见 Nacos。

## 7. 自检

- 能解释“注册”和“发现”分别是谁做什么；
- 知道 namespace/group/service/cluster/instance 的层级；
- 能说出本地轮询实现的三个局限（无健康检查、无推送、重启才更新）；
- 知道 Nacos 2.x 为什么要暴露 8848 和 9848；
- 能解释为什么本项目不直接加 SCA 依赖；
- 能画出 order → product/inventory 的服务发现调用链。
