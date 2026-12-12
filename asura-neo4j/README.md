# asura-neo4j

Spring Data Neo4j（SDN）示例模块：用五个 Repository 演示派生查询、`@GeneratedValue` 主键回填、三种方向的关系映射，以及"存一个对象就顺带存整张子图"的级联行为。

## 1. 这个模块解决什么问题

- SDN 的实体怎么定义（`@Node`、`@Id` + `@GeneratedValue`、`@Property`）；
- 关系怎么映射：`OUTGOING` / `INCOMING` 两个方向、多层嵌套（Node1 → Node2 → Node3）；
- Repository 怎么声明：继承 `Neo4jRepository` 还是 `CrudRepository`，派生查询方法名怎么解析；
- 一个模块要连 Neo4j 时，测试怎么写（Testcontainers + `AbstractNeo4jIntegrationTest`）。

## 2. 运行前提

需要一台 Neo4j 5。用容器最快：

```bash
docker run -d --name asura-neo4j -p 7687:7687 -p 7474:7474 \
  -e NEO4J_AUTH=neo4j/asura-neo4j neo4j:5.26
```

然后：

```bash
mvn -pl asura-neo4j -am clean package -DskipTests=true
java -jar asura-neo4j/target/asura-neo4j-1.1.0-SNAPSHOT.jar
```

端口 **8193**（`SERVER_PORT` 可覆盖）。这个模块没有 REST 接口，端口只为和其它模块保持一致的启动方式；
数据全靠 SDN Repository，验证要跑 `Neo4jRepositoryIT`（Testcontainers 起 Neo4j）。

## 3. 实体与关系

| 实体 | 关系 | 方向 | 说明 |
| --- | --- | --- | --- |
| `City` | — | — | 叶子节点，`name` + `state` |
| `Movie` | — | — | `title` + `released` |
| `Actor` | `LIVED_IN` → `City` | `INCOMING` | 注意方向是"城市指向演员"，所以标 `INCOMING` |
| `Actor` | `ACTED_IN` → `Movie` | `OUTGOING` | 参演 |
| `Actor` | `DIRECTED` → `Movie` | `OUTGOING` | 执导 |
| `Node1` → `Node2` → `Node3` | `REFERENCE_RELATIONSHIP` | 默认 | 三层链式关系用例 |

## 4. Repository 清单

| Repository | 父接口 | 自定义方法 |
| --- | --- | --- |
| `CityRepository` | `Neo4jRepository<City, Long>` | `findOneByNameAndState(String, String)` |
| `MovieRepository` | `CrudRepository<Movie, Long>` | `findByTitle(String)` |
| `ActorRepository` | `CrudRepository<Actor, Long>` | `findByName(String)` |
| `Node1Repository` | `Neo4jRepository<Node1, Long>` | `findByName(String)` → `Optional` |
| `Node2Repository` / `Node3Repository` | `Neo4jRepository<...>` | `findByName(String)` |

## 5. 配置项

| 配置 | 默认值 | 说明 |
| --- | --- | --- |
| `spring.neo4j.uri` | `${NEO4J_URI:bolt://localhost:7687}` | bolt 地址 |
| `spring.neo4j.authentication.username` | `${NEO4J_USERNAME:neo4j}` | 用户名 |
| `spring.neo4j.authentication.password` | `${NEO4J_PASSWORD:asura-neo4j}` | 口令，与 README 第 2 节的演示容器一致；生产必须覆盖 |

## 6. 关键实现说明

**包名必须与 `@EnableNeo4jRepositories` 一致。** 原启动类写的是
`@EnableNeo4jRepositories(basePackages = "com.spring.boot.data.neo4j.repository")`、
`@EntityScan(basePackages = "com.spring.boot.neo4j.entity")`——这是作者旧项目的包名，
本仓库实际是 `org.asura.neo4j.*`。后果是**所有 Repository 都不是 bean**，
启动时上下文能起来（SDN 的 client 是懒连接），但任何 `@Autowired CityRepository` 都报
`No qualifying bean`，8 条测试全红。

**配置不能指向别人的机器。** 原 `spring.neo4j.uri=bolt://192.168.203.132:7687` 是内网地址，
本地跑必然连不上。已改为本地 + 环境变量覆盖。

**测试必须自带数据与断言。** 原测试是手动脚本：9 个方法依赖执行顺序、`findById(25L)` /
`deleteById(7L)` 依赖库里已有数据、唯一"断言"是 Java 的 `assert` 关键字（surefire 默认不开 `-ea`，
等于没有断言）。现在每个用例在 `@BeforeEach` 清库、自造数据、用 JUnit 断言。

## 7. 测试

```bash
mvn -B -pl asura-neo4j -am test                     # 4 条纯单元
mvn -B -pl asura-neo4j -am verify -Pintegration     # 6 条集成（Testcontainers）
```

| 测试类 | 条数 | 类型 | 覆盖 |
| --- | --- | --- | --- |
| `ActorRelationshipsTest` | 4 | 纯单元 | 关系集合首次初始化、重复关系去重、ACTED_IN 与 DIRECTED 互不干扰、同一城市共享节点 |
| `Neo4jRepositoryIT` | 6 | 集成 | 主键回填、派生查询命中与未命中、三种方向的关系跨类型持久化、三层链式关系、改名后旧名消失、`deleteAll` 清空 |

集成测试继承 `asura-test` 的 `AbstractNeo4jIntegrationTest`：容器是 JVM 级单例（不加 `@Container`，
否则第二个测试类会复用指向已停容器的上下文），Docker 不可用时 `disabledWithoutDocker = true` 跳过而不是失败。

## 8. 踩过的坑

- **`@EnableNeo4jRepositories` 的包名写错不会报错**，只会在注入时报 `No qualifying bean`，
  而上下文本身能正常启动（SDN 连接是懒的），很容易误判成"依赖没引"。
- **`@EntityScan` 对 SDN 不是必需的**，`@Node` 注解的类会被自动识别；原代码加上它反而是多余的一层。
- **Neo4j 5 强制认证**，容器必须给 `NEO4J_AUTH`，SDN 必须配 `username` / `password`，
  否则报 `The client is unauthorized due to authentication failure`。
- **Testcontainers 2.x 的 `Neo4jContainer` 不再是泛型类**，写成 `Neo4jContainer<?>` 编译不过。
- **首次跑 IT 要拉 `neo4j:5.26` 镜像**（约 600MB），6 条用例首次耗时 38 秒，之后稳定在十几秒。
- **`deleteAll()` 会连关系一起删**，所以 `@BeforeEach` 里按 `Actor → Movie → City` 的顺序清，
  顺序反了也不会报错，但语义上先删关系端更清楚。
