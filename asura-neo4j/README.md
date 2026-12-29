# asura-neo4j

Spring Data Neo4j（SDN）示例模块：用五个 Repository 演示派生查询、`@GeneratedValue` 主键回填、三类关系映射，以及"存一个对象就顺带存整张子图"的级联行为。

## 1. 这个模块解决什么问题

- SDN 的实体怎么定义（`@Node`、`@Id` + `@GeneratedValue`、`@Property`）；
- 关系怎么映射：统一 `OUTGOING`、多层嵌套（Node1 → Node2 → Node3）；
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
java -jar asura-neo4j/target/asura-neo4j-1.6.10-SNAPSHOT.jar
```

端口 **8193**（`SERVER_PORT` 可覆盖）。这个模块没有 REST 接口，端口只为和其它模块保持一致的启动方式；
数据全靠 SDN Repository，验证要跑 `Neo4jRepositoryIT`（Testcontainers 起 Neo4j）。

## 3. 实体与关系

| 实体 | 关系 | 方向 | 说明 |
| --- | --- | --- | --- |
| `City` | — | — | 叶子节点，`name` + `state` |
| `Movie` | — | — | `title` + `released` |
| `Actor` | `LIVED_IN` → `City` | `OUTGOING` | 关系是 `(actor)-[:LIVED_IN]->(city)` |
| `Actor` | `ACTED_IN` → `Movie` | `OUTGOING` | 参演 |
| `Actor` | `DIRECTED` → `Movie` | `OUTGOING` | 执导 |
| `Node1` → `Node2` → `Node3` | `REFERENCE_RELATIONSHIP` | 默认 | 三层链式关系用例 |

## 4. Repository 清单

| Repository | 父接口 | 自定义方法 |
| --- | --- | --- |
| `CityRepository` | `Neo4jRepository<City, Long>` | `findAllByNameAndState(String, String)` → `List` |
| `MovieRepository` | `CrudRepository<Movie, Long>` | `findByTitle(String)` |
| `ActorRepository` | `CrudRepository<Actor, Long>` | `findAllByName(String)` → `List` |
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

**相等语义只看业务键。** `Actor`（`name + born`）、`City`（`name + state`）、`Movie`
（`title + released`）都用 `@EqualsAndHashCode(onlyExplicitlyIncluded = true)` 显式列出参与比较的字段，
`id` 与三个关系集合都不参与。原因见第 8 节第一条：保存时 SDN 回填 `id`，若 `id` 参与 `hashCode`，
`HashSet` 里的元素会在回填后"找不到"。

**按名字查必须返回 `List`。** `ActorRepository.findAllByName`、`CityRepository.findAllByNameAndState`
返回 `List`：重名演员/城市是常态，原来返回单值时，图里出现第二条同名记录就抛
`IncorrectResultSizeDataAccessException`——不是"查不到"，而是整个查询失败。

**测试必须自带数据与断言。** 原测试是手动脚本：9 个方法依赖执行顺序、`findById(25L)` /
`deleteById(7L)` 依赖库里已有数据、唯一"断言"是 Java 的 `assert` 关键字（surefire 默认不开 `-ea`，
等于没有断言）。现在每个用例在 `@BeforeEach` 清库、自造数据、用 JUnit 断言。

## 7. 测试

```bash
# 单元测试 31 条，不需要 Docker
mvn -B -pl asura-neo4j -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 9 条，Testcontainers 起 neo4j:5.26
mvn -B -pl asura-neo4j -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test
```

行覆盖 **54/56 = 96.43%**（`verify -Pcoverage` 读 `target/site/jacoco/jacoco.xml`）。
未覆盖的 2 行是 `AsuraNeo4jApplication:16-17`，即 `main`——长驻入口不测。

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `entity/ActorTest` | 7 | 两个构造器、三个 setter、`equals/hashCode` 只看 `name + born`（`id` 与关系集合都不参与）、`id` 回填后 `hashCode` 不变且集合仍 `contains`、`toString` 带名字 |
| `entity/ActorRelationshipsTest` | 6 | 关系集合首次懒初始化、重复关系去重、ACTED_IN 与 DIRECTED 方向独立、同一城市共享节点、`addDirector` 追加不覆盖、三个关系字段都必须是 `OUTGOING` |
| `entity/MovieAndCityTest` | 6 | `Movie` 无参构造 + setter（SDN 读取路径）、全参构造 `id` 留给数据库、`City` 的 public 无参构造、以 `name + state` 为业务唯一键、`id` 回填不改变相等性 |
| `entity/NodeChainTest` | 6 | `Node1`/`Node2` 无参构造、`Node2.addNode3` 懒初始化与去重、`Node1` 挂两个 `Node2` 不互相覆盖且不连带初始化 `Node3` 集合、改名后相等性跟着变 |
| `AsuraNeo4jApplicationTest` | 5 | `@EnableNeo4jRepositories` 的 `basePackages` 恰好是 `org.asura.neo4j.repository`、六个 Repository 都在扫描范围内、事务管理与自动配置注解在位、主类可实例化 |

| 集成测试类 | 条数 | 容器 | 覆盖 |
| --- | --- | --- | --- |
| `repository/Neo4jRepositoryIT` | 9 | `neo4j:5.26` | 主键回填、派生查询命中与未命中、跨类型关系持久化、三层链式关系、改名后旧名消失、`deleteAll` 清空、`LIVED_IN` 方向由演员指向城市（并用 Cypher 断言反向为 0）、同名演员两条都返回、删演员只删关系不删城市与电影节点 |

IT 继承 `asura-test` 的 `AbstractNeo4jIntegrationTest`：容器是 JVM 级单例（不加 `@Container`，
否则第二个测试类会复用指向已停容器的上下文），Docker 不可用时 `disabledWithoutDocker = true` 跳过而不是失败；
每个用例 `@BeforeEach` 清六张表，数据全靠用例自造，不依赖库里已有内容。

## 8. 踩过的坑

- **`@EnableNeo4jRepositories` 的包名写错不会报错**，只会在注入时报 `No qualifying bean`，
  而上下文本身能正常启动（SDN 连接是懒的），很容易误判成"依赖没引"。
- **`@EntityScan` 对 SDN 不是必需的**，`@Node` 注解的类会被自动识别；原代码加上它反而是多余的一层。
- **Neo4j 5 强制认证**，容器必须给 `NEO4J_AUTH`，SDN 必须配 `username` / `password`，
  否则报 `The client is unauthorized due to authentication failure`。
- **Testcontainers 2.x 的 `Neo4jContainer` 不再是泛型类**，写成 `Neo4jContainer<?>` 编译不过。
- **首次跑 IT 要拉 `neo4j:5.26` 镜像**（约 600MB），9 条用例首次耗时约 78 秒，之后稳定在 35 秒左右。
- **`deleteAll()` 会连关系一起删**，所以 `@BeforeEach` 里按 `Actor → Movie → City` 的顺序清，
  顺序反了也不会报错，但语义上先删关系端更清楚。
- **`@Data` 会把 `id` 编进 `hashCode`，保存之后就"丢元素"**：`@Data` 的 `equals/hashCode` 含所有字段，
  而 `@GeneratedValue` 会在 `save` 时把 `id` 回填到对象上——同一个 `City` 保存前 `hashCode = f(null, name, state)`、
  保存后 `f(0L, name, state)`，`HashSet<City>` 里按新 `hashCode` 找不到旧桶，`cities.contains(city)`
  于是返回 `false`（实测确认过），后续 `addCity` 会重复挂关系。改用
  `@EqualsAndHashCode(onlyExplicitlyIncluded = true)` 只让业务键参与比较，`id` 与关系集合都排除。
- **`INCOMING` 方向写反了**：原 `LIVED_IN` 标 `INCOMING`，落库成 `(city)-[:LIVED_IN]->(actor)`，
  读起来是"城市住在演员"。改成 `OUTGOING` 后是 `(actor)-[:LIVED_IN]->(city)`；IT 里用
  `MATCH (:Actor)-[:LIVED_IN]->(:City) RETURN count(*)` 断言为 1、反向为 0，避免以后被无声改回去。
- **单值返回 + 重名 = 整个查询抛异常**：`Actor findByName(String)` 遇到两条同名记录抛
  `IncorrectResultSizeDataAccessException`，调用方连第一条都拿不到。真名演员重名很常见（同名不同人），
  必须 `List`。
- **无参构造器不能省**：SDN 读节点走的是"无参构造 + setter"，`City` 的无参构造已从 `protected`
  统一成 `public`（与 `Movie` 一致），删掉就会在容器测试里报实例化失败，而单测（`new City(name, state)`）照样全绿。
- **`Node1:22-23` / `Node2:22-23` 这两个空构造器容易被覆盖率漏掉**：不写 `new Node1()` 就永远是 0 覆盖，
  和"这行没法测"看起来一样，其实是缺一条用例。
