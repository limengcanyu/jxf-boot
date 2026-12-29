# asura-ddd-structure

用 MyBatis-Plus + MySQL 8 演示 **DDD 分层结构**：三个限界上下文（user / order / inventory），
每个上下文内部固定分 `domain` / `application` / `infrastructure` / `web` 四层，
依赖方向只有一条：`web → application → domain`，`infrastructure` 实现 `domain` 定义的仓储接口。
`domain` 包里没有任何 Spring、MyBatis 的 import——这一条是本模块所有取舍的出发点。

端口 **8106**。

## 1. 目录结构

```
org.asura.ddd.structure
├── AsuraDddStructureApplication
├── shared                        # 与业务无关的基础设施
│   ├── exception                 #   DomainException → ResourceNotFound(404)/Conflict(409)/BadRequest(400)
│   ├── model/PageResult          #   自建分页结果，不把 MP 的 IPage 漏到上层
│   └── web/ApiExceptionHandler   #   RFC 9457 problem+json，没有 Exception.class 兜底
├── user
│   ├── domain/model              #   User 聚合 + Address / PhoneNumber 值对象（零框架依赖）
│   ├── domain/repository         #   UserRepository 接口
│   ├── domain/exception          #   UserNotFoundException / DuplicateAccountException
│   ├── api                       #   UserApi：跨上下文调用的唯一入口
│   ├── application               #   UserService（事务边界）+ dto/*Command
│   ├── infrastructure/persistence#   UserEntity / UserMapper / UserConverter / UserRepositoryImpl
│   └── web                       #   UserController + web/dto/*Request,*Response
├── inventory                     #   结构同上，额外有 api/InventoryApi（requireProduct/reserve/release/confirmShipment）
└── order                         #   结构同上，聚合最深：Order + OrderItem + ShippingAddress + OrderStatus
```

分层的判定标准不是"目录摆对了"，而是**能不能脱离 Spring 测**：`OrderTest` 直接 `new` 聚合跑状态机，
不启容器、0.5 秒跑完 7 条。

## 2. 启动

```bash
mvn -pl asura-ddd-structure -am spring-boot:run
# 或
java -jar asura-ddd-structure/target/asura-ddd-structure-1.6.10-SNAPSHOT.jar
```

默认连本地真实 MySQL（库名 `asura_ddd`，连接信息可用 `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` 覆盖），
启动时执行 `db/schema.sql` + `db/data.sql` 重建四张表。没有实例时先起一个：

```bash
docker run -d --name asura-mysql -p 3306:3306 -e MYSQL_ROOT_PASSWORD=PassW0rd321 mysql:8.4
```

种子数据：
2 个用户（`u1` alice、`u2` bob）+ 3 个商品（`p1` 机械键盘 399.00 库存 5、`p2` 显示器 1299.00 库存 0、`p3` 鼠标 99.00 库存 100）。

## 3. 接口

### 用户

```bash
curl -X POST localhost:8106/api/users -H 'Content-Type: application/json' -d '{
  "username":"carol","email":"carol@example.com","countryCode":"+86","phoneNumber":"13800138000",
  "address":{"province":"浙江省","city":"杭州市","district":"西湖区","detail":"文三路 100 号","zipCode":"310000"}}'
# 201 {"id":"...","username":"carol",...,"enabled":true}

curl localhost:8106/api/users/u1
curl -X PUT localhost:8106/api/users/u1 -H 'Content-Type: application/json' -d '{...}'
curl -X POST localhost:8106/api/users/u1/disable
curl -X POST localhost:8106/api/users/u1/enable
```

### 库存

```bash
curl localhost:8106/api/inventory/p1
# 200 {"productId":"p1","productName":"机械键盘","unitPrice":399.00,"quantity":5,"reservedQuantity":0,"available":5}

curl -X POST localhost:8106/api/inventory -H 'Content-Type: application/json' \
  -d '{"productId":"p9","productName":"耳机","unitPrice":199.00,"quantity":10}'
curl -X POST localhost:8106/api/inventory/p9/restock -H 'Content-Type: application/json' -d '{"amount":5}'
curl "localhost:8106/api/inventory?page=1&size=20"
```

### 订单

```bash
curl -X POST localhost:8106/api/orders -H 'Content-Type: application/json' -d '{
  "userId":"u1",
  "shippingAddress":{"province":"浙江省","city":"杭州市","district":"西湖区","detail":"文三路 100 号","zipCode":"310000"},
  "items":[{"productId":"p1","quantity":2}]}'
# 201 {"id":"...","totalAmount":798.00,"status":"PENDING","statusDescription":"待确认",...}
#    此时 p1: quantity=5, reservedQuantity=2, available=3

curl -X POST localhost:8106/api/orders/{id}/confirm   # → CONFIRMED
curl -X POST localhost:8106/api/orders/{id}/pay       # → PAID
curl -X POST localhost:8106/api/orders/{id}/ship      # → SHIPPED，p1: quantity=3, reserved=0
curl -X POST localhost:8106/api/orders/{id}/complete  # → COMPLETED
curl -X POST localhost:8106/api/orders/{id}/cancel    # PENDING/CONFIRMED 才允许，退回占用
curl "localhost:8106/api/orders?userId=u1&status=PENDING&page=1&size=20"
```

状态迁移是**五个独立端点**，不是一个 `PUT /status` 收 `{"status":"PAID"}`：每个端点对应一个业务动作，
审计、限流、权限都能按端点配，也不会出现"客户端传 PENDING 想跳级"。

### 错误响应

统一 RFC 9457，`Content-Type: application/problem+json`，**标题和 detail 都是中文**——
包括框架自己抛的那几类（404/405/415/406），不是英文 reason phrase。改前实测框架错误回的是
`{"title":"Not Found","detail":"No static resource api/nope."}`，与业务错误两套语言。

```
# 三个 409 的标题各不相同：同样是"冲突"，业务含义差很远
库存不足     {"title":"库存不足","status":409,"detail":"商品 p2 库存不足：需要 1，可用 0"}
账号已占用   {"title":"资源已存在","status":409,"detail":"该用户名已被占用：alice"}
状态流转非法 {"title":"当前状态不允许该操作","status":409,
              "detail":"订单当前为 SHIPPED（已发货），无法变更为 CANCELLED（已取消）"}

# 业务 404
{"title":"资源不存在","status":404,"detail":"用户不存在：nobody"}

# 参数校验失败：detail 是概括，逐字段原因在 errors 里
{"title":"参数校验失败","status":400,"detail":"请求参数校验未通过",
 "errors":["items[0].quantity: 数量必须为正数"]}

# 框架错误同形状、同语言
GET  /api/nope                → {"title":"资源不存在","status":404,"detail":"接口不存在：api/nope"}
PUT  /api/inventory/p1        → {"title":"请求方法不支持","status":405,"detail":"该接口不支持 PUT 方法"}
POST /api/orders (text/plain) → {"title":"请求体类型不支持","status":415,"detail":"不支持的请求体类型：text/plain;charset=UTF-8"}
GET  /api/inventory/p1 + Accept: application/xml
                              → {"title":"响应类型不可接受","status":406,"detail":"无法产出客户端要求的响应类型"}
```

标题由异常自己声明（`DomainException#title()`），不是 Web 层按状态码配表：按状态码配的话，
库存不足、账号占用、状态流转这三个 409 只能共用一句话，就会出现"标题说状态不允许，
detail 说没货了"的矛盾。

## 4. 分区边界：跨上下文只走 api 包

`order` 下单需要"用户可用"和"商品存在且能占库存"，这两件事都不允许直接读对方的表或仓储：

```java
userApi.requireActive(command.userId());                       // 不存在/已禁用 → 404
ProductSnapshot product = inventoryApi.requireProduct(pid);    // 取名称与单价，拍进订单行
inventoryApi.reserve(pid, qty);                                // 占用；不够 → 409
```

`InventoryApi` 只暴露 `ProductSnapshot`（record），不返回 `Inventory` 聚合——聚合带行为，
传出去别的地方就能绕过 `reserve` 直接改 `quantity`，边界立刻失效。

## 5. 事务与并发

- **事务边界在 `application` 层**。`OrderService.place` 一个 `@Transactional` 里完成：
  校验用户 → 逐行 `requireProduct` 拍单价 → `Order.place` → 逐行 `reserve` → 保存。
  库存不够时整单回滚，不会留下"占了两个商品、第三个失败"的半成品。
- **聚合自己不带 `@Service`/`@Transactional`**。领域层出现 Spring 注解决定它就是 Service 而不是领域模型。
- **乐观锁兜底**：`@Version` + `OptimisticLockerInnerInterceptor`，`updateById` 返回 0 直接 409，
  不做"最后写入者赢"。
- **发货才真正扣减**：`reserve` 只动 `reserved_quantity`，`ship` 时 `confirmShipment` 把占用转成
  `quantity` 实减。取消则 `release` 退回占用。三个动作成对出现，账才对得上。

## 6. 容易踩的坑

- **`mybatis-plus-join` 会让模块启动即崩**。老代码引了 `mybatis-plus-join-boot-starter`，
  它注册的 `MPJSqlInjector` 引用 `com.baomidou.mybatisplus.core.injector.methods.SelectOne`，
  而 MP 3.5.19 已删掉这个类 → `NoClassDefFoundError`，报错却表现为
  `Property 'sqlSessionFactory' or 'sqlSessionTemplate' are required`，排查方向完全被带偏。
  结论：用 MP 就不要乱加三方增强包，需要 join 直接写 SQL。
- **残留的 `target/classes/mapper/*.xml` 会盖掉新代码**。删掉 `resources/mapper` 后如果没 `clean`，
  MP 的默认 `mapper-locations` 仍会扫到旧 XML 并解析失败（`Cannot find class: ...entity.InventoryEntity`）。
  本地跑测试前先 `mvn clean`。
- **`LambdaQueryWrapper` 没有 `limit()`**。3.5.19 的 `AbstractWrapper` 不提供该方法，
  `selectOne` 在多于一行时会抛异常；唯一键查询用 `selectList(...).stream().findFirst()` 更稳。
- **UI 层别信客户端传的价格**。下单请求里没有 `unitPrice`/`totalAmount` 字段，金额由服务端
  按库存里的价格算；请求体带金额等于把定价权交出去。
- **`Exception.class` 兜底会把 404 变 500**。老代码一个兜底 handler 就把 404、405、415 全变成 500；
  现在只处理三类领域异常，其余交给 `ResponseEntityExceptionHandler` 的默认实现。
- Boot 4 的 Jackson 3 默认 `FAIL_ON_NULL_FOR_PRIMITIVES`，请求体字段一律包装类型 + `@NotNull`，
  否则缺字段时抛的是反序列化异常，错误信息离真实原因很远。
- **"业务上不允许"别用 404**。`User.requireEnabled()` 原来抛 `UserNotFoundException`，
  于是"被禁用的人下单"返回 404，客户端看起来像"这个人不存在"，前端会把他踢去重新注册——一个错误且无法自救的引导。
  现在抛 `ConflictException`（409）：账号是真的，只是此刻不让下单。判断口径：**资源存不存在用 404，存在但状态不允许用 409。**
- **"先查后插"挡不住并发，唯一索引才是最后一道闸**。`register`/`create` 都是先 `findByXxx` 再 `insert`，
  两个并发请求都查到"不存在"，唯一索引只放一个过，另一个抛 `DuplicateKeyException`；
  而 `ApiExceptionHandler` 刻意没有 `Exception` 兜底，不翻译就是 500。三处（注册、改资料、建库存）都接住了，
  按 MySQL 报错里的索引名（`t_user.email` / `t_user.username`）翻回对应的 409。
- **别用"删了再插"实现聚合更新**。`OrderRepositoryImpl.save` 原来每次保存都 `delete` 全部订单行再全量 `insert`，
  于是每次状态流转（confirm/pay/ship/complete）都白重写一遍明细：写放大，而且订单行会短暂消失——
  审计表、CDC 订阅方、只读从库都会看到一次"明细被删了"。订单行只在下单时写一次，之后只改主表。

## 7. 测试

```bash
# 单元测试 145 条（不启 Spring、秒级）——行覆盖 747/747 = 100%，分支 137/137 = 100%
mvn -B -pl asura-ddd-structure -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 集成测试 13 条（Testcontainers 起真实 MySQL 8.4，约 30 秒）
mvn -B -pl asura-ddd-structure -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test

# 跑完清测试容器（只清 Testcontainers 标签，不动自己的库）
docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true")
```

- `OrderTest`（15）——聚合状态机、总价计算、订单行与地址校验，纯 `new`，不启 Spring；null 入参也走一遍，
  确保 `x == null || x.isBlank()` 的前半边被真的执行过。
- `InventoryTest`（11）——占用/释放/发货三件套的边界：超量占用、超量释放、0 数量、null 入参。
- `UserTest`（13）——值对象校验（用户名、邮箱、手机号、邮编）、null 入参与"禁用后不能过 active 检查"。
- `*ServiceTest`（9/7/10）——应用层编排：跨模块调用顺序、事务失败即不落库、409/404 分支，
  以及"先查后插"被唯一索引打断时翻成 409 而不是 500。
- `*RepositoryImplTest`（6/8/8）——仓储的插入/更新分流、乐观锁影响 0 行转 409，
  以及"订单行只在下单时写一次"（`verify(orderItemMapper, never()).delete(any())`）。
- `*ControllerTest`（4/4/4）——请求体到命令的翻译、视图字段（含 `available`、`subtotal`）。
- `*ConverterTest` + `*EntityTest`——主从表字段互转一个不丢。
- `ApiExceptionHandlerTest`（10）——四类领域异常与校验错误的状态码；三个 409 子类型各自的中文标题
  （`InsufficientStockException` 必须是"库存不足"，不能沿用父类的"请求与当前状态冲突"）；
  `handleExceptionInternal` 的 404/405/415/406 与兜底文案；`DomainTimeTest`（2）钉住时间截断到毫秒。
- `OrderFlowIT`（7）——真实 HTTP：下单占库存、发货扣减、取消退回、库存不足 409、商品/用户不存在 404、
  数量 0 被参数校验拦下（400）、按用户分页查询。
- `UserApiIT`（6）——注册 201、用户名/邮箱重复 409、非法邮箱 400、未知用户 404、
  **禁用后下单 409**（跨上下文校验真的生效，且"账号存在但不允许下单"必须与"用户不存在"分开）、改资料生效。

集成测试**不用 `@TestMethodOrder` 串场**：每条用例建自己的商品（`k1`..`k7`），
顺序打乱、单跑一条都成立。

### 时间字段只有一种形状

`createdAt`/`updatedAt` 统一从 `DomainTime.now()` 取（截断到毫秒），库列是 `TIMESTAMP(3)`。
改前是 `Instant.now()`（纳秒）+ `TIMESTAMP`（秒）：创建响应回
`"createdAt":"2026-12-21T10:10:47.126155Z"`，同一份数据读回来是 `"2026-12-21T10:10:12Z"`——
同一字段两种形状，客户端按字符串比对会以为"刚创建就被改过"。

## 8. 上生产前请自查

1. `domain` 包 `grep -r "org.springframework"` 应为空——领域层一旦引框架，分层就只剩目录形状。
2. 跨上下文调用是否全部走 `api` 包？有没有偷偷注入对方的 `*RepositoryImpl`。
3. 每个"读—改—写"的聚合是否都带 `@Version`？没有乐观锁的 DDD 只在单线程里成立。
4. 分页查询是否存在 N+1：订单行应该一次 `IN` 取回，而不是逐单查。
5. 异常映射是否还有 `Exception.class` 兜底？有没有把 404/405 变成 500。
6. `application` 层是否泄漏了 `IPage`、`ApiResponse` 这类框架/协议对象。
7. 订单金额是否由服务端计算？请求体里出现金额字段就要问一句为什么。
8. 状态类拒绝是否用了 409（禁用账号下单、库存不足、状态跳级、乐观锁冲突），而不是混进 404/400。
