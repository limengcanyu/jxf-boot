# asura-mongodb

Spring Data MongoDB 的生产级用法：文档建模、金额精度、分页查询、聚合统计、乐观锁、
跨文档事务（副本集）。**Excel 导出已移出本模块**（归到专门的 Excel/Poi 模块），
这里只负责数据本身。

## 1. 目录结构

```
org.asura.mongodb
├── config/MongoConfig        # BigDecimal↔Decimal128、去掉 _class、事务管理器
├── converter                 # 双向转换器
├── domain/Product            # @Document + @Version 乐观锁 + 复合索引
├── repository/ProductRepository  # 派生查询 + 分页
├── service
│   ├── ProductService        # 查询、分页、聚合统计
│   └── InventoryService      # 跨文档事务（库存转移 + 回滚）
└── web/ProductController
```

## 2. 启动

事务需要**副本集**，单节点 standalone 不行：

```bash
docker run -d --name asura-mongo -p 27017:27017 mongo:7 --replSet rs0
docker exec -it asura-mongo mongosh --eval 'rs.initiate()'
mvn -pl asura-mongodb -am spring-boot:run
```

连接串用 `MONGODB_URI` 覆盖，默认 `mongodb://127.0.0.1:27017/asura?replicaSet=rs0`。端口 8093。

## 3. 接口

| 场景 | 命令 |
| :--- | :--- |
| 新增 | `curl -X POST localhost:8093/mongo/products -H 'Content-Type: application/json' -d '{"name":"键盘","category":"外设","price":399.00,"stock":20,"tags":["hot"]}'` |
| 查询 | `curl localhost:8093/mongo/products/{id}` |
| 分页过滤 | `curl "localhost:8093/mongo/products?category=外设&minPrice=200&page=0&size=10"` |
| 标签查询 | `curl localhost:8093/mongo/products/tags/hot` |
| 聚合统计 | `curl localhost:8093/mongo/products/stats` |
| 库存转移 | `curl -X POST "localhost:8093/mongo/products/transfer?fromId=&toId=&quantity=5"` |

## 4. 关键设计说明

**Boot 4 改了配置前缀**：Mongo 从 `spring.data.mongodb.*` 改为 `spring.mongodb.*`。
用旧 key 不报错，只是静默连默认的 `localhost:27017`——本模块和
`asura-multi-datasource-transaction` 都已改正。

**不要继承 `AbstractMongoClientConfiguration`**。Boot 已自动配置 `MongoClient`，
再继承一份会把数据库名/连接参数夺走（原模块 `getDatabaseName()` 返回空串，等于自废）。

**金额必须转 Decimal128**。MongoDB 没有 BigDecimal，默认序列化成 String，
聚合 `$sum`/`$avg` 直接算不了。`MongoConfig` 里注册双向转换器，落库是 `Decimal128`，读回精度不丢。

**关掉 `_class`**。用 `DefaultMongoTypeMapper(null)`。留着它会污染文档、影响跨语言读取；
确实需要多态再按集合单独开。

**乐观锁用 `@Version`**。并发改同一文档时版本不匹配会抛 `OptimisticLockingFailureException`，
比"后写覆盖先写"安全。库存类字段一定要加。

**事务只在副本集可用**。`@Transactional` 默认只回滚 `RuntimeException`，抛受检异常要写
`rollbackFor = Exception.class`。事务内不要做远程调用，MongoDB 事务默认 60 秒超时。

**聚合用 `MongoTemplate` 拼**，不要硬塞进 Repository 方法名；`$avg` 对 Decimal128 返回 Decimal128，
对 Double 返回 Double，结果解析要兼容两种类型。

## 5. 测试

```bash
mvn -pl asura-mongodb -am verify -Pintegration
```

39 条单元测试（行覆盖 118/118 = 100%，分支 16/16）：

| 测试类 | 条数 | 钉住什么 |
| :--- | ---: | :--- |
| `ProductTest` | 3 | 构造器自动填 `createdAt`；`version` 必须是 `Long` 而非 `long`（新建时为 `null`） |
| `ProductServiceTest` | 10 | 三级查询分支、`page/size` 夹取、`$avg` 的 Decimal128/Double/BigDecimal/`null` 四形态 |
| `InventoryServiceTest` | 6 | 非法数量/源不存在/库存不足都在第一次写之前拦下；目标不存在时确认已扣减（靠事务回滚） |
| `ProductControllerTest` | 10 | 路由与参数绑定；`minPrice=abc` 必须 400；转移失败不吞成 200 |
| `Decimal128ConverterTest` | 4 | 金额往返不丢精度（`0.10` 不能变成 `0.100000000000000005`），标度保留 |
| `MongoConfigTest` | 4 | 直接看 `MappingMongoConverter` 写出的 BSON：无 `_class`、价格是 Decimal128、`Instant` 落成 `Date`；读回无损 |
| `AsuraMongodbApplicationTest` | 2 | `@EnableTransactionManagement` 没被删（删了 `@Transactional` 静默失效） |

12 条集成测试，继承 `AbstractMongoIntegrationTest`（Testcontainers 起**单节点副本集**，
否则事务跑不了）：
- `ProductRepositoryIT`：保存/查询、分页+价格过滤、标签查询与分类计数
- `ProductStatsIT`：按分类聚合（数量/库存/均价）、空集合、404 语义
- `InventoryTransactionIT`：转移成功、目标不存在整体回滚、库存不足不产生写入
- `MongoConversionIT`：无 `_class`、金额是 Decimal128、版本号自增

## 6. 上生产前请自查

- 索引：查询条件要有对应索引（本模块 `category + price` 复合索引），用 `explain("executionStats")` 验证。
- 不要 `findAll()` 扫全表；分页要有上限（本模块限制 size ≤ 100）。
- 文档大小控制在 16MB 以内；无界数组（如日志列表）要拆分集合。
- 事务尽量短，且只包裹必要的写操作。
- 连接串、账号密码走环境变量，不要写进配置文件。