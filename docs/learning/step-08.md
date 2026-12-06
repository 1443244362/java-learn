# Step 08：测试分层与 Testcontainers

> 目标：知道什么该用单元测试、什么该用 MVC 切片、什么必须连真实数据库；测试要能作为重构的安全网，而不是启动一次 Spring 就算“测过了”。

## 1. 测试金字塔

```text
        /\        E2E / 契约测试（少）
       /  \       启动完整服务 + 真实依赖
      /----\      MVC 切片 / 集成测试（中）
     /      \     只启动一层 + mock 其他
    /--------\    单元测试（多）
   /__________\   纯 Java，无 Spring、无 IO
```

越往上：越真实，越慢，越容易受环境影响。
越往下：越快，定位越准，但测不到 SQL/序列化/路由。

订单项目里三层都要有：

| 层 | 例子 | 测什么 |
|---|---|---|
| 单元 | `OrderServiceTest` | 状态机、幂等分支、分页计算 |
| MVC 切片 | `OrderControllerWebMvcTest` | 路由、JSON、校验、异常→HTTP |
| 集成 | `OrderMapperIntegrationTest` | 真实 SQL、列映射、乐观锁 |

## 2. 单元测试：Service 不启动 Spring

```java
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    @Mock OrderMapper orderMapper;
    @InjectMocks OrderService orderService;
}
```

好处：毫秒级，能穷举分支（非法流转、版本冲突、幂等重放）。
注意：mock 的是**边界**（Mapper），不是被测对象本身；不要 mock `OrderService` 再测 `OrderService`。

## 3. MVC 切片：只启动 Web 层

```java
@WebMvcTest(OrderController.class)
@Import(GlobalExceptionHandler.class)
class OrderControllerWebMvcTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean OrderService orderService;
}
```

- `@WebMvcTest` 只加载 Controller、Jackson、Validation、异常处理，不连数据库；
- `@MockitoBean` 是 Spring 6.2+/Boot 4 的写法，替代旧的 `@MockBean`；
- 测试的是 HTTP 契约：状态码、`code`、`Location`、字段名。

`@Import(GlobalExceptionHandler.class)` 是因为切片默认不会自动收集所有 `@RestControllerAdvice`；显式导入后，404/400 的映射才可测。

## 4. 集成测试：真实 MySQL

```java
@SpringBootTest
@Transactional
class OrderMapperIntegrationTest {
    @Autowired OrderMapper orderMapper;
}
```

`@Transactional` 让每个测试方法结束后回滚，测试数据不会留在本地库。
它验证的是 mock 测不到的东西：

- XML 里的列名、`resultType`、下划线转驼峰；
- `useGeneratedKeys` 是否回填 id；
- `WHERE id=? AND version=?` 是否真的只更新一次；
- 数据库 CHECK/FK 是否生效。

代价：需要本地 MySQL、启动 Spring、比单元测试慢一个数量级。

## 5. Testcontainers：让集成测试自带数据库

本机没装 Docker，所以下面的测试没有实际运行；代码形态如下：

```java
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class OrderRepositoryContainerTest {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
    }
}
```

`disabledWithoutDocker = true` 让没有 Docker 的机器跳过，而不是构建失败。
CI 上 Docker 可用时，它自动拉 MySQL 镜像、跑 Flyway、执行测试，不依赖开发机数据库。

依赖（Boot 4 管理版本）：

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-testcontainers</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>junit-jupiter</artifactId>
  <scope>test</scope>
</dependency>
<dependency>
  <groupId>org.testcontainers</groupId>
  <artifactId>mysql</artifactId>
  <scope>test</scope>
</dependency>
```

> 如果使用 Testcontainers 2.x，模块 artifact 可能带 `testcontainers-` 前缀；以 Boot 的 BOM 为准。本项目因 Docker 不可用，暂不引入依赖，避免“写了但跑不了”的假测试。

## 6. 什么时候用哪种

| 场景 | 选择 |
|---|---|
| 状态机、金额计算、分页公式 | 单元测试 |
| 参数校验、JSON 字段、错误码 | MVC 切片 |
| MyBatis XML、Flyway、唯一约束、乐观锁 | 真实 MySQL 集成测试 |
| 服务间 Feign/消息 | 契约测试或 Testcontainers |
| 页面全链路 | 少量 E2E，不要拿它替代单元测试 |

## 7. 改动地图

```text
src/test/java/.../order/
├── OrderServiceTest.java              # 单元
├── OrderControllerTest.java           # standalone MockMvc
├── OrderControllerWebMvcTest.java     # @WebMvcTest 切片（新增）
├── OrderMapperIntegrationTest.java    # 真实 MySQL 集成（新增）
└── OrderServiceApplicationTests.java  # 上下文冒烟
```

## 8. 怎么验证

```powershell
$env:DB_PASSWORD='123456'
.\mvnw.cmd -q test
```

本步实际结果：全部通过；新增 3 个 MVC 切片用例 + 2 个 Mapper 集成用例。
集成测试使用 `@Transactional` 回滚，不会往 `orders` 表留下测试数据。

## 9. 常见坑

| 坑 | 说明 |
|---|---|
| 只写 `contextLoads` | 只能证明 Bean 能创建，证明不了业务 |
| 单元测试里启动 Spring | 慢，且失败原因不聚焦 |
| 用 `@MockBean` 测 Controller 却不断言 JSON | 测不到契约 |
| 集成测试不回滚 | 本地数据越跑越脏，测试互相影响 |
| 测试依赖执行顺序 | 必须能单独跑、任意顺序跑 |
| 用 H2 代替 MySQL 测 SQL | 方言/约束差异会漏问题 |
| 把 Docker 不可用当测试失败 | 应 skip，不应红 |

## 10. 动手练习（约 30 分钟）

1. 给 `OrderServiceTest` 补一个“分页 size 超过 100”的边界（Controller 层）。
2. 把 `OrderMapperIntegrationTest` 改成 Testcontainers 版本，在本机装 Docker 后跑通。
3. 故意把 `OrderMapper.xml` 的 `total_amount` 改成 `amount`，看哪一层测试会红。

## 11. 自检清单

- [ ] 能说出单元/切片/集成各自负责什么。
- [ ] 知道 `@WebMvcTest` 为什么默认不连数据库。
- [ ] 知道 `@Transactional` 测试回滚的原理和局限。
- [ ] 能解释 Testcontainers 解决了“开发机数据库不一致”的什么问题。
