# Step 26：Spring Cloud 工程骨架与版本管理

> 目标：搭出一个**真能跑**的 Spring Cloud 多模块骨架。这一步不写业务，只解决「版本对不上导致启动就崩」这个新手最大的坑。
>
> 说明：本步只给配置和骨架，代码在阶段二拆模块时落地。

---

## 1. 为什么版本是第一道坎

Spring Cloud 不是一个 jar，而是一组**必须版本对齐**的组件。三者错位时的典型症状：

```text
Boot 3.3.x  +  Spring Cloud 2022.0.x   -> NoSuchMethodError
Boot 3.3.x  +  SCA 2023.0.1.0          -> Nacos 自动配置不生效 / gRPC 连不上
Boot 4.x    +  任意 SCA                  -> 根本没有兼容版本
```

报错往往出现在启动阶段，信息还极具误导性（`ClassNotFoundException` 看起来像少依赖，实际是版本冲突）。所以先定版本矩阵，再写代码。

## 2. 版本矩阵（本项目的基准）

| 组件 | 版本 | 对应关系 |
|---|---|---|
| JDK | 21 | Boot 3.3 支持 17~21 |
| Spring Boot | 3.3.4 | 基线 |
| Spring Cloud | 2023.0.3 | 对应 Boot 3.3.x |
| Spring Cloud Alibaba | 2023.0.3.2 | 对应 Spring Cloud 2023.0.3 |
| Nacos | 2.3.x | 注册 + 配置 |
| Sentinel | 1.8.x | 流量治理 |
| Seata | 2.0.x | 分布式事务 |

**记法**：`Spring Cloud 大版本` 绑定 `Boot 大版本`，`SCA` 再绑定 `Spring Cloud`。三者是链式的，不能各自升。

## 3. 多模块结构

```text
java-learn/
├── pom.xml                      # 聚合器 + 统一版本（parent）
├── common/                      # 跨服务共享：ApiResponse / ErrorCode / 工具
├── order-service/               # 8080
├── product-service/             # 8081
├── inventory-service/           # 8082
└── gateway-service/             # 9000（网关单独占端口，别和业务抢 8080）
```

聚合器 `pom.xml`：

```xml
<project>
    <groupId>top.zmplay</groupId>
    <artifactId>java-learn</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <packaging>pom</packaging>

    <modules>
        <module>common</module>
        <module>order-service</module>
        <module>product-service</module>
        <module>inventory-service</module>
        <module>gateway-service</module>
    </modules>
</project>
```

## 4. 统一版本：BOM 而不是逐个写

`dependencyManagement` 只声明版本、不引入依赖，子模块用的时候不写 `<version>`：

```xml
<properties>
    <spring-cloud.version>2023.0.3</spring-cloud.version>
    <spring-cloud-alibaba.version>2023.0.3.2</spring-cloud-alibaba.version>
</properties>

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-dependencies</artifactId>
            <version>${spring-cloud.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
        <dependency>
            <groupId>com.alibaba.cloud</groupId>
            <artifactId>spring-cloud-alibaba-dependencies</artifactId>
            <version>${spring-cloud-alibaba.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

子模块里只写：

```xml
<dependency>
    <groupId>com.alibaba.cloud</groupId>
    <artifactId>spring-cloud-starter-alibaba-nacos-discovery</artifactId>
</dependency>
```

**顺序有讲究**：SCA 的 BOM 放在 Spring Cloud BOM **之后**，让它能覆盖个别组件版本。

## 5. 三种 pom 的关系（最容易搞混）

| 位置 | 放什么 | 放错的后果 |
|---|---|---|
| `dependencyManagement` | 版本号 | 写进 `dependencies` 会强制所有模块引入 |
| `dependencies`（parent 的） | 所有模块都要的依赖 | 放多了，网关被迫引入 web，直接冲突 |
| 子模块 `dependencies` | 该模块真正需要的 | —— |

典型事故：在 parent 的 `<dependencies>` 里放了 `spring-boot-starter-web`，结果 `gateway-service` 也继承了 web，而 Gateway 基于 WebFlux，**同一应用里 MVC 和 WebFlux 共存会导致网关报错**。所以 parent 只放 `dependencyManagement` 和公共插件。

## 6. 网关的依赖隔离

Gateway 必须是纯 WebFlux：

```xml
<!-- gateway-service 只能有 gateway，不能有 starter-web -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-gateway</artifactId>
</dependency>
```

如果 `common` 模块里引入了 `spring-boot-starter-web`，而 gateway 又依赖了 `common`，就会把 MVC 带进来。解决：`common` 里只放纯 POJO（不依赖 web），或用 `<optional>true</optional>`。

## 7. 端口与启动顺序

| 服务 | 端口 | 启动前提 |
|---|---|---|
| Nacos | 8848 / 9848 | 最先起 |
| product-service | 8081 | Nacos |
| inventory-service | 8082 | Nacos |
| order-service | 8080 | Nacos + product + inventory |
| gateway-service | 9000 | 以上全部 |

顺序错了不会"崩"，而是**调用时 503**。排查时先看 Nacos 控制台的服务列表，比看日志快。

## 8. 配置文件分层

```text
application.yaml            # 所有环境通用（服务名、日志级别）
application-dev.yaml        # 本地开发（连本机 middleware）
application-prod.yaml       # 生产（地址全走环境变量）
```

启动指定：`--spring.profiles.active=dev`。**不要把生产密码写进 dev 文件**；环境变量用 `${DB_PASSWORD}` 占位。

> Boot 2.4 之后 `bootstrap.yaml` 默认不再加载，Nacos 配置改用 `spring.config.import`（见 step-29）。老教程里的 `bootstrap.yaml` 照抄会失效。

## 9. 常见坑

| 坑 | 现象 | 说明 |
|---|---|---|
| 三个版本各写各的 | 启动报 `NoSuchMethodError` | 必须用 BOM 链式对齐 |
| parent 的 `dependencies` 塞 web | 网关启动报 MVC/WebFlux 冲突 | parent 只放 `dependencyManagement` |
| `common` 引入 starter-web | 网关被动继承 MVC | common 只放纯 POJO |
| 用 `bootstrap.yaml` | Nacos 配置不生效 | Boot 3 改用 `spring.config.import` |
| 子模块写死版本号 | 升级时漏改一处 | 统一交给 BOM |
| 端口全用 8080 | 只能起一个服务 | 事先规划端口表 |
| 先起业务后起 Nacos | 注册失败但进程不退出 | 按依赖顺序启动 |

## 10. 练习

1. 搭出 5 模块骨架，`mvn -q dependency:tree` 检查每个模块的 Spring Cloud 版本是否一致。
2. 故意在 parent 加 `spring-boot-starter-web`，启动 gateway 观察报错，再撤掉。
3. 写一个 `scripts/start-all.ps1`，按 Nacos → product → inventory → order → gateway 顺序拉起。

## 11. 自检

- 能说出 Boot / Spring Cloud / SCA 三者的版本绑定关系；
- 知道 `dependencyManagement` 和 `dependencies` 的区别；
- 能解释为什么网关不能有 `starter-web`；
- 知道 Boot 3 里 Nacos 配置为什么不用 `bootstrap.yaml`；
- 能排出五个服务的启动顺序并说明原因。
