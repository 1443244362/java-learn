# Step 13：Docker 与 Docker Compose

> 目标：把“本机能跑”变成“一条命令起完整环境”。应用和 MySQL 都进容器，新同事不需要安装数据库、不需要手工执行 SQL。

## 1. 为什么需要容器

没有容器时，新人接手项目通常要：

1. 安装 JDK 21、Maven、MySQL 8；
2. 建库、建用户、执行 SQL；
3. 配环境变量；
4. 处理“我本机 MySQL 是 5.7，你 SQL 用了 8.0 语法”；
5. 处理端口冲突。

Docker 把应用、JRE、依赖、启动命令打成一个镜像；Compose 把应用和数据库编排成一组服务。目标是：

```powershell
docker compose up --build
```

起来后：

- 应用：`http://localhost:8080`
- MySQL：`localhost:3307`（映射到容器 3306，避开本机 3306）
- 数据库结构由 Flyway 自动迁移，不需要手工执行 SQL

## 2. 多阶段构建

`order-service/Dockerfile`：

```dockerfile
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre-jammy
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app \
    && useradd --system --gid app --home-dir /app app
WORKDIR /app
COPY --from=build --chown=app:app /workspace/target/*.jar app.jar
USER app
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
```

两个阶段：

| 阶段 | 作用 | 是否进入最终镜像 |
|---|---|---|
| `build` | Maven + JDK 编译、打可执行 jar | 否 |
| runtime | 只保留 JRE + jar + curl | 是 |

好处：

- 最终镜像没有 Maven、源码、`.m2`，体积小、攻击面小；
- 先拷 `pom.xml` 再拷 `src`，利用层缓存：只改 Java 代码时不会重新下载依赖；
- `--chown=app:app` + `USER app`：容器不以 root 运行；
- `MaxRAMPercentage`：跟随容器内存限制，不写死 `-Xmx`；
- `HEALTHCHECK`：容器编排能判断“进程在”还是“服务真的健康”。

## 3. Compose 编排

根目录 `compose.yaml`：

```yaml
services:
  mysql:
    image: mysql:8.4
    environment:
      MYSQL_DATABASE: java-learn
      MYSQL_USER: zm
      MYSQL_PASSWORD: ${DB_PASSWORD:-123456}
      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:-root123}
      TZ: Asia/Shanghai
    command:
      - --character-set-server=utf8mb4
      - --collation-server=utf8mb4_unicode_ci
    ports:
      - "3307:3306"
    volumes:
      - mysql-data:/var/lib/mysql
    healthcheck:
      test: ["CMD-SHELL", "mysqladmin ping -h 127.0.0.1 -u root -p$$MYSQL_ROOT_PASSWORD --silent"]
      interval: 5s
      timeout: 5s
      retries: 20
      start_period: 20s

  order-service:
    build:
      context: ./order-service
    environment:
      SPRING_DATASOURCE_URL: "jdbc:mysql://mysql:3306/java-learn?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
      DB_USERNAME: zm
      DB_PASSWORD: ${DB_PASSWORD:-123456}
      JWT_SECRET: ${JWT_SECRET:-dev-only-secret-change-me-32-bytes-minimum}
      TZ: Asia/Shanghai
    ports:
      - "8080:8080"
    depends_on:
      mysql:
        condition: service_healthy
    healthcheck:
      test: ["CMD", "curl", "-fsS", "http://localhost:8080/actuator/health"]
      interval: 30s
      timeout: 3s
      retries: 3
      start_period: 40s

volumes:
  mysql-data:
```

关键点：

- **服务名就是 DNS**：容器里连 `mysql:3306`，不是 `localhost:3306`。`localhost` 在容器里指容器自己。
- **`depends_on.condition: service_healthy`**：等 MySQL 健康检查通过再启动应用，避免应用启动时数据库还没准备好。
- **命名卷 `mysql-data`**：容器删了数据还在；`docker compose down -v` 才会删数据。
- **端口映射**：宿主机 3307 → 容器 3306，避免和本机 MySQL 冲突；应用 8080 → 8080。
- **环境变量覆盖**：`SPRING_DATASOURCE_URL` 覆盖 `application.yaml` 里的 localhost 地址，不用为容器单独维护一份配置。
- **没有 `version:` 字段**：Compose V2 已不需要，写了会有 obsolete 警告。

## 4. 环境变量

根目录 `.env.example`：

```text
DB_PASSWORD=change-me
MYSQL_ROOT_PASSWORD=change-me-root
JWT_SECRET=replace-with-at-least-32-bytes-random-secret
```

使用：

```powershell
Copy-Item .env.example .env
# 修改 .env 里的三个值
docker compose up --build
```

`.env` 已在 `.gitignore` 中；不要把真实密码提交。Compose 里的 `${VAR:-default}` 是“没有就用开发默认值”，生产必须显式注入。

## 5. 启动与验证

```powershell
# 构建并启动
docker compose up --build

# 后台启动
docker compose up -d --build

# 看状态（包括 healthy）
docker compose ps

# 看应用日志
docker compose logs -f order-service

# 看 MySQL 日志
docker compose logs -f mysql

# 停止但保留数据
docker compose down

# 停止并删除数据卷（谨慎）
docker compose down -v
```

验证：

```powershell
# 健康检查
curl.exe http://localhost:8080/actuator/health

# 登录
$body = '{"username":"demo","password":"demo123"}'
$login = Invoke-RestMethod -Method Post `
  -Uri http://localhost:8080/api/auth/login `
  -ContentType application/json -Body $body

# 带 token 查订单
$headers = @{ Authorization = "Bearer $($login.data.token)" }
Invoke-RestMethod -Uri http://localhost:8080/api/orders/1001 -Headers $headers
```

首次启动时日志里应看到 Flyway：

```text
Successfully validated 5 migrations
Migrating schema `java-learn` to version "1 - init"
Migrating schema `java-learn` to version "2 - add order audit and constraints"
Migrating schema `java-learn` to version "3 - add order idempotency"
Successfully applied 3 migrations
```

## 6. 镜像与构建上下文

`order-service/.dockerignore`：

```text
target/
.idea/
*.iml
.git/
.gitignore
.gitattributes
mvnw
mvnw.cmd
.mvn/
*.md
```

为什么需要 `.dockerignore`：

- `target/` 可能有几百 MB，打进构建上下文会拖慢 `docker build`；
- `.git/` 包含完整历史，没必要进镜像；
- `.idea/`、`*.iml` 是 IDE 私有文件；
- 构建上下文越小，构建越快，泄露风险越小。

## 7. 本机验证状态

**本机没有安装 Docker**（`docker --version` 不存在），所以本步：

- Dockerfile、compose.yaml、.dockerignore、.env.example 已写好；
- `compose.yaml` 已用 YAML 解析器验证语法；
- **没有实际执行 `docker build` / `docker compose up`**，不能声称镜像可运行。

在有 Docker 的机器上，第一条命令应该是：

```powershell
docker compose up --build
```

如果失败，优先看：

1. 镜像拉取是否成功（网络/代理）；
2. `mvn dependency:go-offline` 是否因私服/网络失败；
3. MySQL 健康检查是否通过；
4. 应用是否因 `JWT_SECRET` 太短启动失败；
5. 8080/3307 是否被占用。

## 8. 生产环境还要补什么

Compose 适合本地和单机演示，不等于生产编排。生产还要：

- 镜像推送到私有 Registry，带不可变 tag（如 git sha），不要用 `latest`；
- 用 K8s Deployment/Service/Ingress 或云平台托管；
- 数据库不要用容器本地卷，使用托管 MySQL/RDS，并做备份；
- 密码/密钥放 Secret 管理器，不放在 Compose 文件；
- 资源限制：`requests/limits`、JVM 堆、连接池上限；
- 滚动更新、就绪/存活探针分开；
- 日志输出到 stdout，由平台采集，不写容器内文件；
- 镜像扫描（Trivy）与基础镜像定期更新。

## 9. 改动地图

```text
order-service/Dockerfile          # 多阶段构建、非 root、健康检查
order-service/.dockerignore       # 缩小构建上下文
compose.yaml                      # mysql + order-service 编排
.env.example                      # 本地环境变量模板
```

## 10. 常见坑

| 坑 | 说明 |
|---|---|
| 容器里连 `localhost:3306` | 连的是容器自己，不是 MySQL 容器 |
| MySQL 没 healthy 就启动应用 | 应用启动时 Flyway 连接失败，容器退出 |
| 把密码写进 Dockerfile/Compose 并提交 | 镜像层和 Git 历史都能看到 |
| 用 `latest` 镜像 | 每次构建结果不可复现 |
| 以 root 运行 | 容器逃逸后果更严重 |
| 不设 JVM 内存上限 | 容器被 OOMKilled，或宿主机内存被吃光 |
| 把 `target/` 打进构建上下文 | 构建慢、镜像大 |
| `down -v` 当普通停止用 | 数据卷被删，本地数据丢失 |
| 生产用 Compose 单机数据库 | 无高可用、无备份、无故障转移 |

## 11. 动手练习（约 30 分钟）

1. 在本机安装 Docker Desktop，执行 `docker compose up --build`，确认 `docker compose ps` 两个服务都 healthy。
2. 修改 `JWT_SECRET` 为 10 个字符，重启应用，观察启动失败和错误信息。
3. 给 `order-service` 加 `deploy.resources.limits.memory: 512M`，观察 JVM 内存行为。
4. 用 `docker image ls` 对比多阶段构建前后镜像大小，解释差异来自哪里。

## 12. 自检清单

- [ ] 能解释多阶段构建为什么能减小镜像。
- [ ] 知道容器里为什么不能用 `localhost` 连另一个容器。
- [ ] 能说出 `depends_on` 的 `service_healthy` 和普通 `depends_on` 的区别。
- [ ] 知道命名卷和绑定挂载的区别。
- [ ] 知道为什么要用非 root 用户运行。
- [ ] 知道 `MaxRAMPercentage` 和 `-Xmx` 的取舍。
- [ ] 知道 Compose 与生产 K8s 的边界。
