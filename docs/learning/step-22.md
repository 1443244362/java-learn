# Step 22：Redis 缓存与分布式锁

> 目标：用 Redis 解决「读多写少」的缓存加速和「多实例并发」的互斥问题，并理解缓存一致性与锁的正确用法。

## 1. 为什么用缓存

订单详情/商品信息这类读多写少的数据，每次都打 MySQL 是浪费。Redis 把热点数据放内存，读延迟从毫秒级降到亚毫秒级。

分层：

```text
请求 → 本地缓存(可选) → Redis → MySQL
```

## 2. 依赖与配置

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-data-redis</artifactId>
</dependency>
```

```yaml
spring:
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: 6379
      timeout: 2s
```

序列化用 `GenericJackson2JsonRedisSerializer` 或 String + 手动 JSON，不要用 JDK 默认序列化（可读性差、跨语言不兼容）。

## 3. 三大缓存问题

| 问题 | 现象 | 解法 |
|---|---|---|
| 穿透 | 查不存在的 key，每次都打库 | 缓存空值 + 布隆过滤器 |
| 击穿 | 热点 key 过期瞬间大量请求打库 | 互斥锁重建 / 逻辑过期 |
| 雪崩 | 大量 key 同时过期 | 过期时间加随机抖动 / 多级缓存 |

## 4. 缓存一致性

写操作后缓存会过期/不一致，常用策略：

- **Cache Aside**：先更新 DB，再删缓存；读时 miss 再回填。简单，但有短暂不一致窗口。
- **延迟双删**：更新后延时再删一次，降低并发窗口。
- **订阅 binlog（Canal）**：DB 变更异步刷新缓存，最终一致。

> 不要追求强一致缓存——缓存本质是「最终一致 + 高性能」，关键写路径以 DB 为准。

## 5. 分布式锁

单机 `synchronized` / `ReentrantLock` 只在单个 JVM 内有效。多实例需要 Redis 分布式锁。

正确姿势：`SET key value NX PX 过期时间`（原子获取 + 自动过期），释放时用 Lua 脚本校验「value 是自己的」再删：

```lua
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end
```

关键点：

- **必须设过期时间**，否则持锁者宕机导致死锁；
- **释放必须校验持有者**，否则 A 的锁被 B 误删；
- **value 用唯一标识**（UUID），区分持有者；
- 续期（watchdog）用 Redisson 处理长任务。

生产建议直接用 **Redisson**（封装了看门狗、可重入、公平锁），不要手写有漏洞的锁。

## 6. 常见坑

| 坑 | 说明 |
|---|---|
| 锁不设过期 | 宕机死锁，所有实例卡住 |
| 释放不校验持有者 | A 业务超时后 B 拿到锁，A 释放把 B 的锁删了 |
| 用 `SETNX` + `EXPIRE` 分两步 | 两步不原子，中间宕机锁永久存在 |
| 缓存和 DB 双写无顺序 | 造成脏缓存 |
| 大 key / 热 key | 大 key 拖慢、热 key 打爆单分片 |
| 缓存当主存储 | 丢失后无法恢复，写路径必须落库 |

## 7. 练习

1. 给商品详情加 Cache Aside 缓存，用 JMeter 对比命中前后 P99。
2. 用 Redisson 实现「下单扣库存」的分布式锁，模拟两个实例并发扣减。
3. 故意不设锁过期时间，杀掉持锁进程，观察死锁并解释为什么。
