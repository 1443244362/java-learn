# Step 09：日志、traceId 与 Actuator

> 目标：一次请求的所有日志能用一个 id 串起来；线上能通过 `/actuator/health` 判断服务是否活着；日志级别可调，不靠改代码。

## 1. 为什么需要 traceId

一个请求会经过 Filter、Controller、Service、Mapper，每层都可能打日志：

```text
OrderController 收到请求
OrderService 查询订单
OrderMapper 执行 SQL
```

没有 traceId 时，多个并发请求的日志交错在一起，根本分不清哪几行属于同一次请求。MDC（Mapped Diagnostic Context）是 SLF4J 提供的线程级上下文，日志 pattern 用 `%X{traceId}` 就能自动带上。

## 2. Filter 的位置

```text
HTTP 请求
  │
  ▼
TraceIdFilter        ← 先生成/读取 traceId，放入 MDC
  │
  ▼
Spring MVC / Controller / Service / Mapper
  │
  ▼
TraceIdFilter finally ← 清理 MDC
```

Filter 必须最先执行，所以用 `@Order(Ordered.HIGHEST_PRECEDENCE)`。
必须在 `finally` 里 `MDC.remove`，否则线程池复用时会串号。

## 3. 实现

```java
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "traceId";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceId = sanitize(request.getHeader(HEADER));
        if (traceId == null) {
            traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        }
        MDC.put(MDC_KEY, traceId);
        response.setHeader(HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
```

`sanitize` 只接受 1–64 位的 `[A-Za-z0-9._-]`。原因：

- 防止客户端塞超长 header；
- 防止换行等字符伪造日志行（log injection）；
- 保持 traceId 可被日志系统检索。

## 4. 日志 pattern

`src/main/resources/logback-spring.xml`：

```xml
<pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%X{traceId:-no-trace}] %logger{36} - %msg%n</pattern>
```

`%X{traceId:-no-trace}` 表示 MDC 没有值时显示 `no-trace`，避免启动日志出现空白方括号。

效果：

```text
2026-12-06 22:46:00.077 DEBUG [no-trace] c.e.o.order.OrderMapper.insert - ==> Preparing: INSERT ...
2026-12-06 22:46:23.000 DEBUG [demo-trace-1] c.e.o.order.OrderService - 查询订单 id=1001
```

## 5. 日志级别

```xml
<root level="INFO">
    <appender-ref ref="CONSOLE"/>
</root>
<logger name="com.example.orderservice" level="DEBUG"/>
```

- 自己代码 DEBUG，方便本地看 SQL 和分支；
- 框架保持 INFO，避免 Hikari/Spring 刷屏；
- 生产用 `logging.level.com.example.orderservice=INFO` 覆盖，不用改 XML。

## 6. Actuator

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics
  endpoint:
    health:
      show-details: always
  info:
    env:
      enabled: true
```

- `/actuator/health`：给负载均衡/K8s 探针用；
- `/actuator/info`：版本、应用名；
- `/actuator/metrics`：JVM、HTTP、连接池指标，Prometheus 可抓。

`show-details: always` 只适合本地。生产应改成 `when-authorized`，否则数据库地址、磁盘路径会泄露。

健康检查返回：

```json
{
  "status": "UP",
  "components": {
    "db": {"status": "UP"},
    "diskSpace": {"status": "UP"},
    "ping": {"status": "UP"}
  }
}
```

## 7. 改动地图

```text
common/TraceIdFilter.java             # 新增：traceId + 响应头
resources/logback-spring.xml          # 新增：日志格式
resources/application.yaml            # actuator + info
src/test/.../common/TraceIdFilterTest.java
```

## 8. 怎么验证

```powershell
curl.exe -D - -o NUL -H "X-Request-Id: demo-trace-1" http://localhost:8080/api/orders/1001
```

响应头应包含：

```text
X-Request-Id: demo-trace-1
```

同时控制台日志的 `[demo-trace-1]` 与请求对应。

```powershell
curl.exe http://localhost:8080/actuator/health
curl.exe http://localhost:8080/actuator/info
```

本步实际验证：自定义 header 被原样返回；health 为 `UP`，db/diskSpace/ping 都 UP。

## 9. 常见坑

| 坑 | 说明 |
|---|---|
| 只生成 traceId 不清理 MDC | 线程池复用导致日志串请求 |
| 信任任意 header | 超长/换行会造成日志注入 |
| 用 `System.out.println` | 没有级别、没有上下文、不能采集 |
| 在循环里打大对象 | 日志 IO 会拖慢接口 |
| 生产开 DEBUG + 全量 SQL | 日志量爆炸，磁盘打满 |
| health 暴露全部细节 | 泄露内网地址和磁盘路径 |
| 把 health 当业务监控 | 它只说明进程/连接活着，不说明下单成功率 |

## 10. 动手练习（约 30 分钟）

1. 给 traceId 加一个 `X-Span-Id`，模拟父子调用。
2. 把日志改成 JSON 格式（logstash-logback-encoder），思考为什么生产更适合 JSON。
3. 给 `/actuator/metrics/http.server.requests` 加一个自定义 tag（如订单状态）。

## 11. 自检清单

- [ ] 能说出 MDC 的线程绑定和清理时机。
- [ ] 知道 Filter 为什么要在 MVC 之前。
- [ ] 能解释日志注入是什么。
- [ ] 知道 health/info/metrics 各自给谁用。
