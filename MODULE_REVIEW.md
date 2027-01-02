# 模块审计与整改计划

## 1. 目标与判定标准

每个模块的目标是**生产级可用的示例**：别人可以照抄，抄到项目里不出事。

按七条判定，全部满足才算达标：

| # | 维度 | 判定方式 |
| :--- | :--- | :--- |
| 1 | 能跑 | 有启动类与配置，`mvn -pl <module> -am package` 通过，多启动类模块显式声明 mainClass |
| 2 | 无坑 | 示例代码本身无 bug（jwt 的密钥解码、RSA 双密钥那类问题） |
| 3 | 生产写法 | 异常不吞（无 `printStackTrace`）、业务代码用 slf4j、口令与密钥不硬编码、有超时/重试/分页/资源释放 |
| 4 | 示例在主代码 | 核心示例不能只存在于测试目录 |
| 5 | 可测 | `*Test` 无外部依赖且有真实断言，`*IT` 归 integration profile |
| 6 | 文档一致 | `ARCHITECTURE.md` 的描述与实际代码相符 |
| 7 | 结构清晰 | 包按职责划分：分层包（config/domain/service/web/controller）为骨架，横切关注点单独成包（如 tenant），业务异常统一进模块根 `exception`、请求体进 `dto` 或 `web.dto`，不留 `support`/`common`/`api` 这类混装包（`./scripts/check-skeleton-packages.sh` 自动判定） |

## 2. 现状基线（2026-12-07 扫描，81 个模块）

| 指标 | 数值 | 说明 |
| :--- | :--- | :--- |
| 测试文件总数 | 201 | 分布在 74 个模块 |
| 含断言的测试文件 | 20 | 仅占 10%，其余是 `contextLoads` 或打印 |
| 仅一个启动类的模块 | 12 | 见 4.5 |
| 主代码里 `printStackTrace` | 26 处 | 集中在 http-client、redisson、rocketmq、async、netty |
| 主代码里 `System.out.println` | 约 50 个文件 | 部分是演示 main（可接受），部分是 service/controller（不合格） |
| 硬编码数据库口令 `PassW0rd321` | 24 处 | 主要在 shardingsphere 各 profile |
| 明文签名密钥 | 2 处 | `asura-ai`、`asura-security` 的 JWT secret |
| 无测试模块 | 5 个 | batch、common、custom-starter、custom-starter-test、redisson-interface |

结论：**除 `asura-camunda`（流程行为测试）和 `asura-jwt`（纯单元测试）外，全仓没有可依赖的回归测试**。其余模块一旦改动，只能靠人眼看。

## 3. 单模块作业流程

1. 审计（只读）：列出真 bug、该优化的点、该补测试的点，给出改动范围
2. 立基线：先把现有行为钉成测试（含失败路径）
3. 修问题：测试从红到绿
4. 功能优化：向第 1~6 条标准靠拢，测试保持绿
5. **类结构优化（强制，不允许跳过）**：按第 7 条把包重新归位——横切关注点（多租户、审计、限流）从
   `support` 这类杂包抽成独立包，业务异常移到 `exception`，请求/响应体移到 `dto`，转换器进 `converter`；
   只移动文件不改行为，移动后必须重跑全部测试。**判定标准是可执行的**：

   ```bash
   ./scripts/check-module-structure.sh <module>   # 必须输出"合规"
   ```

   脚本检查三条硬规则：`*Exception` 不得停在 `service`/`web`/`support`/`common` 等通用包（须进 `*.exception`，
   或待在 `lock`、`tenant` 这类它自己的功能包）；`*Request`/`*Response`/`*Dto`/`*Command` 等不得停在通用包
   （须进 `*.dto`，`domain`/`entity` 里的领域对象不计）；`*Converter` 须进 `*.converter`。
   操作顺序固定为"**先跑脚本看违规 → 动手移文件 → 再跑一次到合规**"——不看脚本就等于没做。
   这一步单独提交，diff 应当只有 `rename` 加 `package`/`import` 行，方便 review 时只关注结构
6. 收口：更新本文档、`ARCHITECTURE.md` 与模块 README，单独提交

验收：`mvn -pl <module> -am test` 绿、秒级、无新增运行时依赖、行为不变（修 bug 除外）；
有 `*IT` 的模块还要跑 `mvn -pl <module> -am verify -Pintegration`；
`./scripts/check-module-structure.sh <module>` 输出"合规"——这一条不过，第 6 步不许开始。

## 4. 批次计划与逐模块记录

**历史记录已归档**：4.1–4.6.312 的全部逐模块审计、批次收口与理由，原样迁到
`docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`（**只读，一字未改**）。
这样做的原因很实际：这份文件曾涨到 1.6 MB / 20,602 行，谁要查"某个模块为什么这么改"都得打开全量；
而真正还会被引用的是最近几十条。

| 号段 | 内容 | 位置 |
| --- | --- | --- |
| 4.1–4.6.312 | 五批整改、空壳清理、覆盖率、变异测试、文档护栏 | `docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md` |
| 4.6.313 起 | 新条目继续追加在本文件末尾 | 本文件 |

规矩不变：编号连续、只增不改；`./scripts/check-doc-numbers.sh` 会把两个文件一起扫，
重号或缺号当场判红。
### 4.6.313 文档瘦身：两份"查一次要开全量"的长文档拆开

**问题**：`MODULE_REVIEW.md` 1.63 MB / 20,602 行、`TESTING.md` 373 KB / 3,165 行。
两者都自称"索引式文档"，实际是**正文比读者需要的多两个数量级**：

| 文件 | 病灶 | 后果 |
| :--- | :--- | :--- |
| `MODULE_REVIEW.md` | 4.6.1–4.6.100 占 15,698 行（77% 的行数、约 1.25 MB），真正还会被引用的是最近几十条 | 任何一个 AI/人想查"某模块为什么这么改"都得把 1.6 MB 读进上下文 |
| `TESTING.md` | 第 8 节"各模块测试现状"2,090 行 / 251 KB，是模块 README 与 `MODULE_REVIEW` 的**第三份拷贝** | 三处数字各写一遍，只有模块 README 被 `check-doc-numbers.sh` 校验，第三份只涨不校 |

**修法**（只搬不改，历史一个字都不动）：

1. `TESTING.md` 第 8 节正文 2,089 行原样迁到 `docs/testing/MODULE-NOTES.md`（顶部加一句"冻结、只读"）；
   第 8 节换成"查数字的两条命令 + 三个样板指路"，不再手抄任何模块的数字。
2. `MODULE_REVIEW.md` 的 4.1–4.6.312 原样迁到 `docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`；
   主文件只留第 1–3 节（判定标准 / 基线 / 六步流程）、第 4 节的**归档索引表**、第 5 节（全局待确认）。
   编号从 **4.6.313** 续，新条目追加在 §4 索引之后、§5 之前。
3. `check-doc-numbers.sh` 的条目编号唯一性判定从"只读 `MODULE_REVIEW.md`"改成
   "主文件 + `docs/history/MODULE_REVIEW-*.md` 一起扫"，收尾那行也打印真实扫描范围——
   否则重号可以从归档里绕过去。
4. 9 处交叉引用（`README` / `AGENTS` / `PROJECT_CONTEXT` / `ARCHITECTURE` / `TESTING` 内的
   4.5、4.12、4.25、4.6.226、4.6.238 等）改指归档卷；指向第 3 节、第 5 节的引用不用改，它们仍在主文件。

**实测数字**：

| 指标 | 改前 | 改后 |
| :--- | ---: | ---: |
| `MODULE_REVIEW.md` | 20,602 行 / 1.63 MB | **102 行 / 4.7 KB** |
| `TESTING.md` | 3,165 行 / 373 KB | **1,096 行 / 124 KB** |
| 归档卷（只读，不参与日常阅读） | — | 20,615 行 / 逐模块笔记 2,098 行 |

`./scripts/check-doc-numbers.sh`：问题 0 处、条目编号 **306 条，最新 4.6.312**（拆前后条数一致，没丢条目）；
`./scripts/check-script-safety.sh`：23 个脚本全过；`./scripts/healthcheck.sh --all`：**PASS 13 / FAIL 0**（28s）。

反向验收：向主文件临时追加 `### 4.6.100` → 脚本报
`docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md:15774 条目编号重复「### 4.6.100」`，退出码 1；
删掉临时行后回到"问题 0 处"。说明扩扫是真的在扫归档，不是只扫主文件。

**边界**：归档卷只读——不再追加、不修既有条目（"只增不改"同样适用）；
`4.6.241`–`4.6.243` 三条当年用了二级标题，原样保留，编号检查与拆前一样不覆盖这三条（不是本次引入的缺口）。

**改动文件**：`TESTING.md`、`MODULE_REVIEW.md`、`docs/testing/MODULE-NOTES.md`（新增）、
`docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`（新增）、`scripts/check-doc-numbers.sh`、
`README.md`、`AGENTS.md`、`PROJECT_CONTEXT.md`、`ARCHITECTURE.md`。
### 4.6.314 asura-pulsar 97.82% → 100%：四个"归因假象"行是被结构坑的，不是被指标坑的

**问题**：这是全仓最后一个"按行覆盖算还差六行"的模块。README 当时把它写成"JaCoCo 归因假象，永远显示 0"：

| 缺口 | 当时判断 |
| :--- | :--- |
| `AsuraPulsarApplication:23-24`（`main`） | 长驻进程入口，真调用会留退不出的 JVM |
| `BilledOrder:47,50,53,55` | 三元里 `: illegal(...)`；异常确实抛了、`illegal` 方法体覆盖 12 次，但 JaCoCo 归到被调方法行，"属于归因假象" |

**修法**（关键：改结构，不是绕过指标）：

1. `BilledOrder.nextStatus`：嵌套三元 `status == X ? Y : illegal(type)` 改成
   `switch` 各分支 `if (...) throw illegal(type); yield ...`；`illegal()` 从"抛异常的 `OrderStatus`"
   改成"返回 `OrderEventRejectedException`"。**改完四行立刻被记上**——所以原来那四行不是纯归因假象，
   是"三元里的抛异常调用"这种写法让 JaCoCo 把整块算成未执行。行为一字未变（消息文本没改，5 条状态机用例原样绿）。
2. `main`：照 `asura-netty` 的范式，`mockStatic(SpringApplication.class)` 调 `main(args)`，
   断言 `SpringApplication.run(eq(AsuraPulsarApplication.class), same(args))`——不启端口、不留线程。
3. 两个空值短路分支（`PulsarTopics` 的 `requireText`、`OrderEvent` 的 `orderId`）：
   原来只测空白串，`value == null ||` 的左半边没人走；各补一条 `null` 用例（配置漏项、外部系统少发字段给的都是 `null`）。

**实测数字**：

| 指标 | 改前 | 改后 |
| :--- | ---: | ---: |
| 行覆盖 | 269/275 = 97.82% | **275/275 = 100%** |
| 分支覆盖 | 75/80 = 93.75% | **80/80 = 100%** |
| 方法 / 指令 | 85 方法、指令 1194/1200 | **85/85、1200/1200** |
| 单元测试 | 93 条 | **96 条**（+main 委托 1、+两个 `null` 2） |
| 集成测试 | 18 条 | 18 条（`it-check.sh asura-pulsar` 全绿，清 2 容器 3 孤儿卷） |
| 变异测试 | 121 变异 | **118/118 killed = 100%**（重构后三元变异体变少，得分不降） |

文档同步：`asura-pulsar/README.md` 重写覆盖率段（不再写"归因假象"），
并按实际用例修正四行漂移的每类条数（`OrderEventTest` 6→7、`PublisherTest` 5→6、`PulsarTopicsTest` 5→8、`ApplicationTest` 3→4）；
`scripts/coverage-baseline.txt` pulsar `97.82 → 100.00`、`scripts/mutation-baseline.txt` `121 → 118`（同为 100%，只跟实际变异体数）。

**改动文件**：`asura-pulsar/src/main/java/org/asura/pulsar/domain/BilledOrder.java`、
`asura-pulsar/src/test/java/org/asura/pulsar/{AsuraPulsarApplicationTest,config/PulsarTopicsTest,domain/OrderEventTest}.java`、
`asura-pulsar/README.md`、`scripts/coverage-baseline.txt`、`scripts/mutation-baseline.txt`。
### 4.6.315 asura-http-client 覆盖到 100%：两个 catch 兜底靠抽接缝才测到

**问题**

| 位置 | 缺口 | 为什么之前没测 |
| --- | --- | --- |
| `OkHttpClientUtil.fingerprint` | 行 178–180 `catch (NoSuchAlgorithmException)` | SHA-256 是 JDK 必备算法，正常 JRE 上 `getInstance` 不会失败 |
| `OkHttpClientUtil.buildVerifyCaClient` | 行 203–204 `catch (IOException \| NoSuchAlgorithmException \| KeyStoreException \| KeyManagementException)` | 同上，且 `SSLContext.getInstance/init` 正常也不失败 |

README 原写 200/209 = 95.7%，比基线 98.08/208 还旧一版——覆盖率段整体重写。

**修法**

1. 抽两条包内可见接缝：`static MessageDigest newSha256Digest()`、`static SSLContext newTlsContext(TrustManager)`；
   `fingerprint` 改为包内可见并在内部调用前者，`buildVerifyCaClient` 改为调用后者。
2. 测试用 `mockStatic(OkHttpClientUtil.class, CALLS_REAL_METHODS)` + `thenThrow`：
   分别抛 `NoSuchAlgorithmException` / `KeyManagementException`，断言包装后的 `IllegalStateException` 文案与 `assertSame(cause, ...)`。
3. 正常路径零改动：缓存键仍是证书指纹、SSL 工厂、超时与连接池参数一律照旧，5 条既有客户端用例原样绿。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| 行覆盖 | 208/211（基线 98.08） | **211/211 = 100%** |
| 分支 | 53/54 | **54/54 = 100%** |
| 指令 | 841/871（README 旧数字） | **878/878** |
| 单测 | 71 条 | **73 条** |
| 集成测试 | 11 条 | 11 条全绿（清 2 容器 0 孤儿卷） |
| 变异 | 98.6%（74 变异体） | **98.7%，killed 75/76，存活 1 为已登记等价变异** |

**改动文件**

- `asura-http-client/src/main/java/org/asura/okhttp/util/OkHttpClientUtil.java`：新增 `newSha256Digest()` / `newTlsContext(TrustManager)` 两条接缝，`fingerprint` 放宽为包内可见
- `asura-http-client/src/test/java/org/asura/okhttp/util/OkHttpClientUtilTest.java`：+2 条兜底用例（19 条）
- `asura-http-client/README.md`：覆盖率段重写、单测 73 条、`OkHttpClientUtilTest` 17→19、`RestTemplateConfigTest` 2→3
- `scripts/coverage-baseline.txt`：`asura-http-client 98.08 208` → `100.00 211`
- `scripts/mutation-baseline.txt`：`asura-http-client 98.6 74` → `98.7 76`

### 4.6.316 asura-jwt 覆盖到 100%：RSA 取不到的那条 catch 也变成可断言的行为

**问题**

| 位置 | 缺口 | 原来怎么记的 |
| --- | --- | --- |
| `JJwtRsaUtils.generateKeyPair` | 行 91–92 `catch (NoSuchAlgorithmException)` | README 写"只能靠 mock 静态方法硬造，属于永远走不到的防御代码" |

差 2 行、行覆盖 143/145 = 98.62%，基线就停在 98.62/145 上不动。

**修法**

1. 把 `KeyPairGenerator.getInstance("RSA")` 提成包内可见的 `static KeyPairGenerator newRsaKeyPairGenerator()`，
   `generateKeyPair` 在 try 里调它；正常路径（`initialize` + `generateKeyPair`）一行没改。
2. 测试放在 `org.asura.jwt.utils` 包下（接缝故意不对外暴露，只有同包能调）：
   `mockStatic(JJwtRsaUtils.class, CALLS_REAL_METHODS)` + `thenThrow(NoSuchAlgorithmException)`，
   断言 `IllegalStateException`、文案「RSA 密钥生成失败」、cause 就是原异常。
3. 原 `JJwtRsaUtilsTest`（`org.asura.jwt` 包）不动，新增 `JJwtRsaUtilsFailoverTest` 一条，避免把跨包可见性放宽到 public。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| 行覆盖 | 143/145 = 98.62% | **146/146 = 100%** |
| 分支 / 方法 / 类 | 44/44、34/34、9/9 | **44/44、35/35、9/9** |
| 指令 | 544/551 | **553/553** |
| 单元测试 | 85 条 | **86 条** |
| 集成测试 | 2 条 | 2 条全绿（`it-check.sh asura-jwt`，清 3 容器 0 孤儿卷） |
| 变异测试 | 52 变异体 100% | **53/53 killed = 100%**（新增 1 个变异体，全部杀死） |

**改动文件**

- `asura-jwt/src/main/java/org/asura/jwt/utils/JJwtRsaUtils.java`：新增 `newRsaKeyPairGenerator()` 接缝，`generateKeyPair` 改调用它，Javadoc 从"测不到的防御分支"改成说明接缝用途
- `asura-jwt/src/test/java/org/asura/jwt/utils/JJwtRsaUtilsFailoverTest.java`：新增，1 条兜底用例
- `asura-jwt/README.md`：覆盖率段重写（146/146、53/53）、单测 85→86、表格补 `JJwtRsaUtilsFailoverTest`
- `scripts/coverage-baseline.txt`：`asura-jwt 98.62 145` → `100.00 146`
- `scripts/mutation-baseline.txt`：`asura-jwt 100.0 52` → `100.0 53`
### 4.6.317 asura-elasticsearch 分支补到 100%：假分支删掉、空白原话补一测

**问题**

| 位置 | 缺口 | 性质 |
| --- | --- | --- |
| `ApiExceptionHandler.originalJacksonMessage` 循环条件 | 行 278 有 1 个分支未覆盖 | `type != null && type != Object.class` 里 `type != null` **永远为真**——`getSuperclass()` 链以 `Object` 为终点，`type != Object.class` 先判死，判不到 null。假分支，任何测试都杀不掉 |
| 同一方法第 285 行 | 1 个分支未覆盖 | `message instanceof String text && !text.isBlank()` 的"空白串"一侧没有用例 |

行覆盖原本已是 294/294 = 100%，卡的是分支 147/149 = 98.66%，基线一直停在 98.64/294，`--check-baseline` 每轮报 UP +1.36 却没抬。

**修法**

1. 循环条件去掉 `type != null &&`，只留 `type != Object.class`，并在代码里写明"走到 Object 必然结束，再判 null 是假分支"。行为完全等价（`cause` 非 null，链必然止于 Object）。
2. 新增 `unreadableWhenOriginalMessageIsBlank` 与配套的 `BlankGetter.JsonMappingException`（`getOriginalMessage()` 返回三个空格），断言 `detail` 退回通用文案且非空白。
3. `scripts/mutation-equivalents.txt` 里两条等价变异登记的行号随代码位移 `:280 → :282`，理由不变。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| 行覆盖 | 294/294 = 100% | **294/294 = 100%** |
| 分支覆盖 | 147/149 = 98.66% | **147/147 = 100%** |
| 方法 / 指令 | 90/90、1477 | **90/90、1475**（删掉一个恒真判定） |
| 单元测试 | 106 条 | **107 条** |
| 集成测试 | 20 条 | 20 条全绿（`it-check.sh asura-elasticsearch`，清 13 容器 0 孤儿卷） |
| 变异测试 | 98.8%、164 变异体 | **98.8%、killed 161/163**（存活 2 个仍是已登记等价变异） |

**改动文件**

- `asura-elasticsearch/src/main/java/org/asura/elasticsearch/web/exception/ApiExceptionHandler.java`：循环条件去掉恒真的 `type != null`
- `asura-elasticsearch/src/test/java/org/asura/elasticsearch/web/exception/ApiExceptionHandlerTest.java`：+1 条空白原话用例（`ApiExceptionHandlerTest` 34→35）
- `asura-elasticsearch/README.md`：测试段改 107 条单元、行/分支 100%、变异 98.8%（161/163）
- `scripts/coverage-baseline.txt`：`asura-elasticsearch 98.64 294` → `100.00 294`
- `scripts/mutation-baseline.txt`：`asura-elasticsearch 98.8 164` → `98.8 163`
- `scripts/mutation-equivalents.txt`：两条登记行号 `:280` → `:282`

### 4.6.318 发版闸门抓到 asura-sse 心跳偶发多 1 次：stop() 先关闸门再关调度器

**问题**

发版闸门第 2 段（全仓 install + 覆盖率，含集成测试）偶发红：

```
SseHeartbeatTest.stopStopsScheduling:88  expected: 1L  but was: 2L
```

`stop()` 原来只有一句 `scheduler.shutdownNow()`。中断只是"请求"：已经在跑的那一轮 `beat()` 照样会把
`broadcaster.heartbeat()` 和 `heartbeats.incrementAndGet()` 做完，于是 `stop()` 返回之后 `count()` 还会自己加 1。
测试先 `stop()` 再读 `count()` 当基准，读到的是"还没落地的那一轮快照"，200ms 后那一轮落地就多 1。
不是测试写得刁，是**"stop 之后不再心跳"这条不变量本来就不成立**——容器关闭瞬间还可能有一次心跳写进已关闭的 emitter。

**修法**

1. `beat()` 与 `stop()` 共用一把 `gate` 锁 + 一个 `running` 标志：
   `beat()` 进锁先看 `running`，false 直接返回；`stop()` 先拿锁把 `running` 置 false，再 `shutdownNow()`。
   于是要么某一轮在 `stop()` 拿到锁之前已经结束，要么它看到 `running == false` 什么都不做，两种情况都不会在 `stop()` 返回后再写一次。
2. `beat()` 从 `private` 放宽为包内可见（只为测试能手打一轮，验证闸门确实生效）。
3. 新增 `beatAfterStopIsIgnored`：`stop()` 之后手工调 `beat()`，断言 `count()` 不变、`broadcaster` 一次都没被调用。
4. 保留原来的 `stopStopsScheduling` / `contextClosedStopsScheduling`：现在它们的前置条件真的成立了，不再是"赌时间窗"。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| 行覆盖 | 347/347 = 100% | **356/356 = 100%** |
| 分支覆盖 | 104/104 = 100% | **106/106 = 100%** |
| 指令 | 1834/1834 | **1851/1851** |
| 单元测试 | 96 条 | **97 条** |
| 集成测试 | 20 条 | 20 条全绿（`it-check.sh asura-sse`，无容器） |
| 变异测试 | 99.4%、174 变异体 | **99.4%、killed 173/174**（存活 1 仍是已登记等价变异） |

**改动文件**

- `asura-sse/src/main/java/org/asura/sse/connection/SseHeartbeat.java`：新增 `gate` + `running` 闸门，`beat()` 包内可见，`stop()` 先置 false 再关调度器
- `asura-sse/src/test/java/org/asura/sse/connection/SseHeartbeatTest.java`：+1 条 `beatAfterStopIsIgnored`（`SseHeartbeatTest` 5→6）
- `asura-sse/README.md`：单测 97 条、行 356/356、分支 106/106、`SseHeartbeatTest` 6 条
- `scripts/coverage-baseline.txt`：`asura-sse 100.00 347` → `100.00 356`

### 4.6.319 发版闸门连红两次查到底：MEMORY_ERROR 伪装成断言退步 + 一条靠写入顺序碰运气的排序用例

**问题（两件事，先查错的那件）**

1. 发版闸门第 6 段连续两次判 `asura-ai-alibaba` 96.1% < 基线 96.4%。单独跑却总是 96.4% PASS。
   实测连跑三次得 `349 / 348 / 348` killed，**存活列表一模一样（13 条，全是已登记等价变异）**，
   差额对不上任何存活变异——去翻 `mutations.xml` 才看到真相：

   | status | 条数 | 脚本原来怎么算 |
   | --- | --- | --- |
   | `KILLED` | 340 | 算 killed |
   | `TIMED_OUT` | 8 | 算 killed |
   | `SURVIVED` | 13 | 算存活（已登记等价） |
   | `MEMORY_ERROR` | 1 | **两个都不是，被静默丢掉** |

   `MEMORY_ERROR` 是 minion 分到的堆不够、变异体根本没跑完。它是环境问题，却被记成"分数掉了 0.3 个点"。

2. `VectorStoreServiceImpl.search` 的 `List::sort` 变异体时而存活（`search:104 removed call to List::sort`）。
   原来的排序用例用默认 namespace 里 3 条文档，而 `members()` 的迭代顺序就是写入顺序（`LinkedHashSet`）：
   写入顺序什么时候恰好等于"相似度降序"，删掉 `sort` 也能过。

**修法**

1. `mutation-check.sh`：解析时把 `MEMORY_ERROR` + `RUN_ERROR` 单独数出来（第 6 个字段），一旦 >0 且当前不是单线程，
   就打印「N 个变异体因 minion 内存不足没跑完，降 1 线程重跑一次」并重跑；单线程下仍有则打出条数并说明
   "这部分不是断言问题"。顺手把 mvn 调用抽成 `run_pit()`（原崩溃重试与新重试共用），`TESTING.md` 第 9 条补上这条口径。
2. `VectorStoreServiceImplTest.sortedByScoreDescending` 换成独立 namespace、**按相似度升序写入**：
   不排序就一定拿到升序结果，`sort` 被删必然红。第三条（Spring Boot）相似度低于阈值会被过滤，
   所以断言是"≥2 条、严格降序、第一名是北京"。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| asura-ai-alibaba 变异（连跑 3 次） | 96.4 / 96.1 / 96.1（349/348/348） | **96.4 / 96.4 / 96.4（349/362，13 存活全为登记等价）** |
| `search:104` sort 变异 | 时而存活 | **稳定被杀死** |
| 单测条数 | `VectorStoreServiceImplTest` 19 条 | 19 条（改写而非新增） |
| 集成测试 | 10 条 | 10 条全绿（`it-check.sh asura-ai-alibaba`，无容器残留） |
| 脚本自检 | 23 个脚本 | 23 个脚本全过（`check-script-safety.sh`） |

**改动文件**

- `scripts/mutation-check.sh`：`run_pit()` 抽取；`MEMORY_ERROR`/`RUN_ERROR` 计数 + 降线程重跑一次
- `asura-ai-alibaba/src/test/java/org/asura/ai/alibaba/service/impl/VectorStoreServiceImplTest.java`：排序用例改成独立 namespace + 升序写入
- `TESTING.md`：第 9 条补"PIT 软失败（MEMORY_ERROR/RUN_ERROR）单独认"的口径

### 4.6.320 asura-kafka 补到 100%：死信 handler「自己也失败」的兜底从来没被执行过

**问题**

单测口径 99.10%（221/223 行、指令 97.55%），缺口全在 `KafkaErrorHandlingConfig.dltErrorHandler()`
里那个 recoverer lambda（114–115 行）：它只在"死信消费者处理死信也失败"（如 tracker 抛异常）时执行。
原来的测试只断言了 handler 的退避参数与 `commitRecovered`，**从没真调一次**。

这条路径正好是"死信风暴"的防线，两件事都只能在这里证：

1. 这里若挂了 `DeadLetterPublishingRecoverer`，处理不了的消息会继续投下一级死信，主题自己长出来；
2. 日志若不带 topic/partition/offset，出事后根本找不到是哪一条。

**修法**

1. 新增 `dltFailureItselfIsLoggedAndCommitted`：取 `dltContainerFactory` 的 `commonErrorHandler`，
   走公开入口 `DefaultErrorHandler.handleOne(ex, record, consumer, container)` 真跑一次
   （配置是 `FixedBackOff(0, 0)`，第一次就 recover），`Consumer` 与容器用 mock。
2. 断言两条业务结果，而不是"没抛异常"：返回 `true`（已处理 → 偏移照常提交，不会原地重放）；
   日志必须同时含「死信处理失败」+ topic + `partition=1` + `offset=77`。日志用 logback
   `ListAppender` 抓，跑完 `detachAppender`，不污染其它用例。
3. 主代码零改动，只补测试。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| asura-kafka 单测覆盖率 | 行 99.10%（221/223）、指令 97.55% | **行 / 分支 / 指令 / 方法 全 100%**（223 行、66 分支、1100 指令、65 方法） |
| 单测条数 | 79 | 80（`KafkaErrorHandlingConfigTest` 7 → 8） |
| 集成测试 | 15 条 | 15 条全绿（`it-check.sh asura-kafka`，无容器无孤儿卷） |
| 变异 | 103/103 = 100.0% | 103/103 = 100.0% PASS（27 秒） |

**改动文件**

- `asura-kafka/src/test/java/org/asura/kafka/config/KafkaErrorHandlingConfigTest.java`：+1 条用例
- `asura-kafka/README.md`：单测条数 79 → 80、覆盖率段改成四口径 100%、测试表补这条覆盖什么
- `scripts/coverage-baseline.txt`：`asura-kafka 99.10 223` → `100.00 223`

### 4.6.321 asura-fastexcel 补到 100%：两处"正常走不到"的分支，一处是接缝、一处是 NPE 隐患

**问题**

1. `FastFieldSetter#getFieldValue` 的 `catch (IllegalAccessException)`（223–224 行）从未执行：
   `getField` 里已经 `setAccessible(true)`，`field.get` 不会抛。但这条 catch 删不掉（方法声明了检查异常），
   删了调用方拿到的就是 `IllegalAccessException`，签名跟着变。
2. `ExcelDataGenericAnalysisEventListener#rejectCellsOutsideHead` 的 `columnIndex == null` 侧分支没走过。
   它不是多余判断：列号为 null 的格子若放过去，拼报错文案时 `columnIndex + 1` 会 NPE，
   越界检查就从"能读懂的行列提示"变成 500。

**修法**

1. `FastFieldSetter` 抽包内可见接缝 `static Object readField(Field, Object)`，`getFieldValue` 改调它；
   测试用 `mockStatic(FastFieldSetter.class, CALLS_REAL_METHODS)` 让接缝抛 `IllegalAccessException`，
   断言 `RuntimeException` + 文案「字段读取失败：probe」+ `hasCause(blocked)`。
2. 越界判断抽成 `static boolean isOutsideHead(Integer columnIndex, Map<Integer, String> headByIndex)`，
   语义写成 `columnIndex != null && !headByIndex.containsKey(columnIndex)`；测试三条：
   null → `false`（不越界，也不许 NPE）、已知列 → `false`、未知列 → `true`。
3. 主代码只做等价抽取，行为不变。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| asura-fastexcel 单测覆盖率 | 行 99.61%（515/517）、分支 167/168 = 99.4%、指令 99.63% | **行 / 分支 / 指令 / 方法 全 100%**（519 行、170 分支、2176 指令、105 方法） |
| 单测条数 | 102 | 104（`FastFieldSetterTest` 30 → 31、`ExcelDataGenericAnalysisEventListenerTest` 15 → 16） |
| 集成测试 | 18 条 | 18 条全绿（`it-check.sh asura-fastexcel`，无容器无孤儿卷） |
| 变异 | 基线 210 条变异体 100.0% | 213/213 = 100.0% PASS（40 秒），新增的 3 条变异体全被杀死 |

**改动文件**

- `asura-fastexcel/src/main/java/org/asura/fastexcel/util/FastFieldSetter.java`：抽 `readField()` 接缝
- `asura-fastexcel/src/main/java/org/asura/fastexcel/util/ExcelDataGenericAnalysisEventListener.java`：抽 `isOutsideHead()`
- `asura-fastexcel/src/test/java/org/asura/fastexcel/util/FastFieldSetterTest.java`：+1 条（`wrapsIllegalAccessException`）
- `asura-fastexcel/src/test/java/org/asura/fastexcel/util/ExcelDataGenericAnalysisEventListenerTest.java`：+1 条（`nullColumnIndexIsNotOutsideHead`）
- `asura-fastexcel/README.md`：条数 102 → 104、覆盖率段改成四口径 100%
- `scripts/coverage-baseline.txt`（`99.61 518` → `100.00 519`）、`scripts/mutation-baseline.txt`（`100.0 210` → `100.0 213`）

### 4.6.322 asura-batch 补到 100%：兜底分支一直挂着"别为覆盖率伪造对象"的免死金牌

**问题**

1. `BatchJobExplorerFactoryBean#createJobExecutionDao` 的 `catch (Exception)`（27–28 行）从未执行。
   README 原来写着"这个 catch 永远进不去，别为了覆盖率去伪造一个能过断言又创建不出 DAO 的 DataSource"——
   结论对（不该伪造 DataSource），但因此把这条分支永久豁免了。
2. `JobExecutionResponse` 三个分支从没走过：`collect` 的"集合为 null"；`if (throwable != null && seen.add(throwable))`
   的 null 元素侧；`describe` 的"消息只有空白"侧。另外 `visibleContextOf` 的 null 键侧也没走过，
   而它正是"拼 `batch.` 前缀时 NPE → 快照接口 500"的那条。

**修法**

1. `BatchJobExplorerFactoryBeanTest` 加 `BrokenInstanceDaoFactoryBean`：重写 `createJobInstanceDao()`
   直接抛 `IllegalStateException`，再调一次 `createJobExecutionDao()`。绕开 `afterPropertiesSet()`
   （它自己会先建一遍 DAO），只补一个 mock 的 `JdbcOperations`。断言 `IllegalStateException` +
   文案「装配 JobExplorer 的 JobInstanceDao 失败」+ `hasRootCauseMessage`。**没有伪造 DataSource。**
2. `JobExecutionResponse`：`collect(...)` 从 private 放开到包内可见（注释写明是为了能喂"框架造不出来"的输入）；
   新增 `static boolean isVisibleContextKey(Object key)`，语义 `key instanceof String name && !name.startsWith("batch.")`。
   顺带修掉一个真问题：原来 `key != null && !key.startsWith(...)` 在键是非 String 时会 CCE，现在一律不吐。
3. 三条用例：null 集合 + null 元素 + 同实例重复（只留一条）；空白消息 → 「(无消息)」；null 键/非 String 键/`batch.*` 键都不可见。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| asura-batch 单测覆盖率 | 行 99.27%（408/411）、分支 121/125 = 96.8% | **行 / 分支 / 指令 / 方法 全 100%**（412 行、127 分支、1714 指令、104 方法） |
| 合并口径（单测 + IT） | 行 398/400 = 99.5%（README 旧数） | **100%**（行 412、分支 127、方法 104、类 27/27） |
| 单测条数 | 87 | 91（`JobExecutionResponseTest` 12 → 15、`BatchJobExplorerFactoryBeanTest` 1 → 2） |
| 集成测试 | 24 条 | 24 条全绿（`it-check.sh asura-batch` 清 2 容器；合并口径复跑后清 7 容器，0 残留） |
| 变异 | 基线 162 条 100.0% | 160/164 killed = 100.0% PASS（4 条 `NO_COVERAGE` 不计分，28 秒） |

**改动文件**

- `asura-batch/src/main/java/org/asura/batch/web/dto/JobExecutionResponse.java`：`collect` 放开包内可见、新增 `isVisibleContextKey`（并修掉非 String 键的 CCE）
- `asura-batch/src/test/java/org/asura/batch/web/dto/JobExecutionResponseTest.java`：+3 条
- `asura-batch/src/test/java/org/asura/batch/config/BatchJobExplorerFactoryBeanTest.java`：+1 条与 `BrokenInstanceDaoFactoryBean`
- `asura-batch/README.md`：条数 87 → 91、覆盖率段改成四口径 100%、删掉已过期的"73.7% 不是缺口"段
- `scripts/coverage-baseline.txt`（`99.27 411` → `100.00 412`）、`scripts/mutation-baseline.txt`（`100.0 162` → `100.0 164`）

### 4.6.323 asura-code-executor 补到 100%：两处"环境不可达"其实一处该改成抛、一处只差一个 mockStatic

**问题**

1. `AsuraCodeExecutorApplication:19-21` 的 JRE 兜底（`log.error` + `System.exit(1)`）从没被执行过，
   README 把它记成"测它就是关掉测试 JVM，故意不测"。这条判断是"整个模块的核心能力不成立"，
   一个模块最要紧的判断反而永远没有构建去跑，是这份豁免真正的问题所在。
2. `SystemUtils:39` 的 `getSystemJavaCompiler() != null` 的 false 侧同理被豁免，理由写成"要走到它就得换 JRE"。
   `ToolProvider` 是静态方法，`mockStatic` 就能返回 null，根本不必真去换环境。
3. 中间试过两条路线都不成，留个记录免得下次再走：
   - 把退出拆成 `JvmExit.exit(int)` 接缝、单测 stub 它抛标记异常：`System.exit` *确实*没被调到，
     但 `JvmExit.exit` 的方法体与调用行在 JaCoCo 里都不算覆盖（异常从调用行抛出，行尾探针不可达），
     覆盖率反而从 99.40% 掉到 99.10%、方法 74/75；
   - 再套一层"子进程探针 `ExitCodeProbe`"验退出码：子进程里跑的执行 JaCoCo 主进程记不到，同样白做。

**修法**

1. 启动类 JRE 分支改成 `throw new IllegalStateException("当前是 JRE 环境，没有 javac，无法编译代码；请换 JDK 25 运行")`。
   **JVM 退出码仍然是 1**（未捕获异常 → 非零退出），但 `throw` 行每次构建都会被跑到，堆栈还直接给出死在哪一行。
   顺带删掉同分支的 `log.error`：异常消息就是那条提示，不必打两遍（原来是两条一模一样的文案）。
2. `AsuraCodeExecutorApplicationTest` 把 `jreEnvironmentExitsBeforeStartingSpring` 改成
   `jreEnvironmentFailsBeforeStartingSpring`：`mockStatic(SystemUtils)` 走 false 侧，断言异常类型 + 消息含「没有 javac」「JDK 25」，
   再 `spring.verifyNoInteractions()` 钉住"失败之前不许已经把上下文拉起来"；删掉子进程那条与两个接缝文件。
3. `SystemUtilsTest` 加 `missingCompilerMeansJre`：`mockStatic(ToolProvider)` 让 `getSystemJavaCompiler()` 返回 null，断言判定为 false。

**实测数字**

| 项 | 改前 | 改后 |
| --- | --- | --- |
| asura-code-executor 单测覆盖率 | 行 328/330 = 99.4%、分支 134/136、方法 72/72 | **行 332/332、分支 136/136、指令 1668/1668、方法 74/74 全 100%** |
| 合并口径（单测 + IT） | 未单独复核 | **100%**（行 332、分支 136、方法 74、类 13/13） |
| 单测条数 | 118 | 120（`AsuraCodeExecutorApplicationTest` 5 → 6、`SystemUtilsTest` 6 → 7） |
| 集成测试 | 16 条 | 16 条全绿（`it-check.sh asura-code-executor`：16/0/0/0，清 3 容器 1 孤儿卷，残留 0） |
| 变异 | 基线 156 条 98.7% | 155/156 killed = 99.4% PASS（存活 1 条已在 `mutation-equivalents.txt` 登记，46 秒） |

**改动文件**

- `asura-code-executor/src/main/java/org/asura/code/executor/AsuraCodeExecutorApplication.java`：JRE 分支 `System.exit(1)` → `throw new IllegalStateException`，去掉重复的 `log.error`
- `asura-code-executor/src/test/java/org/asura/code/executor/AsuraCodeExecutorApplicationTest.java`：JRE 用例改断言异常与 `verifyNoInteractions`，删子进程用例
- `asura-code-executor/src/test/java/org/asura/code/executor/util/SystemUtilsTest.java`：+1 条 `missingCompilerMeansJre`
- `asura-code-executor/README.md`：条数 118 → 120、覆盖率段改成四口径 100%、把"永久不可达"两段换成这次的改法记录
- `scripts/coverage-baseline.txt`（`99.39 330` → `100.00 332`）、`scripts/mutation-baseline.txt`（`98.7 156` → `99.4 156`）

### 4.6.324 asura-batch 基线记错了口径：4.6.322 写进去的 100% 是"单测 + IT"，不是基线口径

**问题**

1. 4.6.322 收尾时把 `scripts/coverage-baseline.txt` 的 `asura-batch` 改成 `100.00 412`，
   README 也写成"单测与合并口径均 100%"。真实情况是**只有合并口径 100%**：
   单测口径是 398/412 = 96.60%，缺的 14 行一行都跑不到。
2. 成因是测量顺序：同一个 `target/` 里 `jacoco.exec` 默认 `append=true`，先跑过 `-Pintegration`
   再跑 `-Dtest='!*IT'`，报告里混着上一轮 IT 的探针数据，读出来就是"单测 100%"。
   这次发版闸门（全仓 `install -Pcoverage`）换了个干净的 `target`，才把这 14 行照出来：
   `asura-batch 100.00% → 96.60% (-3.40)` 直接判 FAIL，红在"模块级基线"这一步。
3. 这 14 行的性质要写清楚，免得下一轮有人去刷：
   - `JdbcPersonRepository` 的构造器 + `findAll()` + `count()`（13 行）——要真 `JdbcClient` 连库；
   - `BatchConfiguration.personWriter` 里那条参数映射 lambda（4 行，行号 85–88）——只有 writer 真往库里写才执行；
   - `AsuraBatchApplication:10` 的隐式构造器（1 行）——单测只调静态 `main`，没人 new 它。
   （行数相加是 18，实际未覆盖 14 行：构造器与 `count()` 的行区间有重叠。）

**修法**

1. 基线改回真值 `96.60 412`，并在 `scripts/coverage-baseline.txt` 头部的"已知的结构性低值"里
   加一条说明它为什么天生到不了 100%（真库 IT 才能走到，合并口径 100%），以及"这一格掉下去才要管"。
2. `asura-batch/README.md` 的覆盖率段改成两套数字分开写：单测 398/412 = 96.60%（分支 127/127、方法 98/104）、
   合并口径 412/412 四口径 100%，并写明"要为这 14 行在单测里 mock JdbcClient / 伪造 ResultSet，是拿假对象换数字，不做"。
3. 没有改任何生产代码或测试代码——这一轮只纠正数字的出处。

**实测数字**

| 项 | 改前（文件里写的） | 实测（干净 target 的单测口径） |
| --- | --- | --- |
| asura-batch 单测覆盖率 | 100.00%（412/412） | **96.60%（398/412）**，分支 127/127、方法 98/104 |
| asura-batch 合并口径 | 100% | 100%（行 412、分支 127、方法 104、类 27/27） |
| 单测条数 | 91 | 91（一条没少，只是这些行本来就只有 IT 走到） |
| 发版闸门 | — | 预跑 `--skip-it` 21 分 06 秒，红在"模块级基线 asura-batch"这一步 |

**改动文件**

- `scripts/coverage-baseline.txt`：`asura-batch 100.00 412` → `96.60 412`，头部加"结构性低值"说明与 4.6.322 的口径记错备注
- `asura-batch/README.md`：覆盖率段拆成单测 / 合并两套数字，写清 14 行是哪几处、为什么不去刷

### 4.6.325 启动冒烟：产物本身从来没有人碰过（`java -jar` 起不起得来）

**问题**

单测跑 `target/classes`、IT 跑 `target/test-classes`，两者都直接读源码树里的配置。
于是这几样**从来没有被任何检查点走到**：`spring-boot-maven-plugin` 的 repackage 结果、
`Main-Class` / `Start-Class`、嵌套 jar（`BOOT-INF/lib`）的类加载、被打进 jar 的 `application.yml`。
换句话说"测试全绿但打出来的 jar 起不来"在这仓库里是空门——覆盖率 100%、变异 100%、体检 13 项 PASS 都拦不住它。

**修法**

1. 新增 `scripts/smoke-start.sh`：对名单里的模块逐个 `java -jar <当前版本的 jar> --server.port=0`，
   等到日志出现 `Started <...> in <N> seconds`（超时 90s），再等 2 秒确认进程还活着，然后 TERM→KILL 收掉。
   判据只有这两条：**验"起得来"，不验"对不对"**——后者是 IT 的活，掺进来只会让脚本又慢又脆。
2. 新增 `scripts/smoke-baseline.txt`（棘轮）：21 个**不依赖任何外部服务**的模块，
   本机没起 MySQL/Redis/Kafka/Nacos/Consul 也能到 `Started`。能进不能出，出一行要在本文件写原因。
   不在名单的三类（要 MySQL 的 11 个、要 Consul/Camunda/Redis 的 3 个、根本没有 `Main-Class` 的 4 个库模块）
   连同原因写进 `TESTING.md` 第 12 节。
3. `release-check.sh` 插入第 6 步（`--skip-it` 也跑，install 已产出 jar，成本约 4 分钟），
   变异顺延为第 7、清理为第 8；`TESTING.md` 第 11 节步骤表、第 12 节正文、`AGENTS.md`、
   `PROJECT_CONTEXT.md` 同步。

**过程中真踩到的三个坑（都写进了脚本注释与 TESTING 第 12 节）**

1. **按 mtime 挑 jar 会挑到旧版本**：每个 `target/` 里躺着 1.3.0 起历次版本的 jar，
   第一次试跑挑中的是 `1.6.9-SNAPSHOT`，等于在给一个已经不存在的版本做冒烟。
   改成只认根 pom 当前 `version` 的产物，缺 jar 直接判 FAIL 并给出 `mvn -pl <模块> -am -DskipTests install`。
2. **`<classifier>exec</classifier>`**：`asura-auto-configuration` 的主 jar 是纯库（无 `Main-Class`），
   fat jar 是 `-exec.jar`。第一版脚本因此把它误判成"没起来"。现在按 `$m-$VERSION.jar` →
   `$m-$VERSION-exec.jar` 顺序取第一个带 `Main-Class` 的；两个都没有则判"库模块"。
3. **运行中的脚本不能改**：验证期间编辑了正在跑的 `smoke-start.sh`，bash 按字节偏移继续读文件，
   直接 `syntax error near unexpected token`。这是操作事故不是脚本缺陷，但值得记一笔——
   长跑脚本要么别动，要么先复制一份再改。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 名单 | 21 个模块（探测过全部 39 个带 boot 插件的模块：21 起得来、14 起不来、4 个是库模块） |
| 终验（`1.6.10` 产物） | **21/21 PASS，exit 0**，单个 2.7~11.0 秒，全程约 4 分钟 |
| 反向验证 | `./scripts/smoke-start.sh asura-consul` → `FAIL`、`exit 1`，原因行给出 Consul 配置资源缺失；证明它真会红 |
| 缺产物 | `asura-restful` 在建 1.6.10 产物前跑 → `NOJAR` + 明确的 install 命令，不再"通过" |
| 库模块 | `asura-common` → `SKIP jar 里没有 Main-Class，是库模块不是应用` |
| 脚本自检 | `check-script-safety.sh --strict`：24 个脚本全部通过（新增 1 个） |
| 残留 | 跑完 `ps aux | grep asura-.*\.jar` 为 0 |

**改动文件**

- `scripts/smoke-start.sh`（新增）：启动冒烟主体，含 jar 选择、超时、存活复核、TERM→KILL、失败原因提取
- `scripts/smoke-baseline.txt`（新增）：21 个模块 + 不在名单的三类及原因
- `scripts/release-check.sh`：插入第 6 步"启动冒烟"，后续步骤号顺延
- `TESTING.md`：第 11 节改成八步并把冒烟写进表；新增第 12 节（判据、baseline 规矩、三类排除、三个坑、用法）
- `AGENTS.md`：第 7 节补一行——改打包配置 / `application.yml` / 新增可启动模块时加跑 `smoke-start.sh`
- `PROJECT_CONTEXT.md`：快速命令加 `smoke-start.sh`，发版流程第 1 步补全 `--yes --with-deps --with-mutation`

### 4.6.326 文档审计：把"写的时候是对的"和"现在还对"分开

**问题**

冒烟那一轮加进来以后没系统清过文档。逐条跟实物比对，找到 9 处**现在就是错的**（不是历史记录）：

| 位置 | 文档说 | 实际 |
| --- | --- | --- |
| `README.md` 测试基线 | 180 个测试类 / 909 条用例；全量 302 类 / 1474 条；行覆盖率 76.43% | 单测 835 类 / 5694 条；行覆盖率 99.65%（含 IT）/ 99.58%（仅单测） |
| `README.md` CI | 只有 `structure`、`full` 两个 job | 四个：`deps`（定时+手动）、`structure`、`mutation`（3 分片）、`full` |
| `TESTING.md` §11 | "所以第 **3** 步有两条断言"；覆盖率 99.20% / 98.46% | 覆盖率两条断言在**第 4 步**；99.58% / 99.65% |
| `TESTING.md` §6.5 | 全量 60~90 分钟 | 1.6.9 实测 125 分 02 秒（含冒烟与变异） |
| `release-check.sh` 头注释 | 步骤只列到 7（无冒烟）；`--with-mutation` 约 2 分钟；`--skip-it` 约 25 分钟 | 八步（第 6 步冒烟）；变异本机约 30 分钟；`--skip-it` 实测 17 分 47 秒 |
| `release-check.sh` `--help` | `sed -n '2,31p'` | 头部注释已到第 33 行，"退出码"那行被截掉 |
| `AGENTS.md` §3 | release-check 60-90 分钟；四道闸不含冒烟 | 约 2 小时；补一句指向第 7 节末的冒烟条件 |
| `PROJECT_CONTEXT.md` | 父 POM 示例 `<version>1.6.0</version>`；发版要改 57 份 md | 外部消费者照抄会拉老版本 → 改 1.6.9；1.6.9 实际是 76 pom + **58** 份 md |
| `docs/docker/` | `Dockerfile` 用 17-jre-alpine + `-Djarmode=layertools` + `...loader.JarLauncher`；`Docker.md` 指向已删除的 `spring-boot-prometheus`；`docker-mysql.md` 写成 `-p 3307:3307`、`mysql_native_password` | Boot 4 已移除 layertools（实测报 `Unsupported jarmode`）、启动器换成 `...loader.launch.JarLauncher`、target 是 Java 25；3307 右边必须是容器内 3306；MySQL 8.4 默认没有 native_password 插件 |

**修法**

1. 能算的算、能跑的跑，不猜：测试条数从 surefire/failsafe 报告统计；`layertools` 是否可用直接
   `java -Djarmode=layertools -jar ... list` 试；Dockerfile 改完**真构建 + 真起容器**。
2. 会持续漂移的总数不写死在 README：改成覆盖率（可一条命令复核）+ 指向
   `check-doc-numbers.sh --tsv`，避免下一轮又变成"76.43%"这种化石。
3. `TESTING.md` §9.5 那张 66 行的变异表改标题为"各模块收口当天的实测"并加一句"权威值在
   `scripts/mutation-baseline.txt`"——表里 9 个模块的变异数已随后续改动变化（batch 162→164、
   fastexcel 210→213、code-executor 98.7%→99.4% 等），逐行改等于重写，标清口径更诚实。
4. 引用已删除模块的两份旧笔记（`docs/arthas`、`docs/docker/Docker.md`）保留文件、加历史横幅、
   把标识符换成现在真实存在的模块与包名，不删用户的笔记。
5. `MODULE-NOTES.md` 的"99 个模块"改为"99 条（含已删除模块）"——仓库只有 75 个模块，原话会被读成矛盾。

**实测数字**

| 项 | 结果 |
| --- | --- |
| Dockerfile | `docker build` 成功；`docker run` 后日志 `Started AsuraBasicApplication in 9.744 seconds`；容器已删 |
| 分层解压 | `-Djarmode=tools ... extract --layers` 解出 `dependencies/lib`、`application/app.jar`，按该布局本地 `java -jar` 起得来（5.097s） |
| 反向证据 | 未加 `mkdir -p extracted/snapshot-dependencies/lib` 时 `docker build` 直接失败（`/build/extracted/snapshot-dependencies/lib: not found`）——无 SNAPSHOT 依赖的模块必踩 |
| 文档数字 | `check-doc-numbers.sh`：319 条、最新 4.6.326、问题 0 处 |
| 端口标注 | `check-doc-ports.sh`：75 个模块一致 |
| 脚本自检 | `check-script-safety.sh --strict`：24 个脚本全过 |
| 全仓体检 | `healthcheck.sh --all`：PASS 13 / FAIL 0（53s） |

**改动文件**

- `README.md`：测试基线换成覆盖率口径 + 指向 `--tsv`；CI 表补 `deps`/`mutation`；MODULE-NOTES 口径
- `TESTING.md`：§11 步骤号与覆盖率数字；§6.5 全量耗时；§9.5 表标题与权威值说明；§8 迁出说明
- `AGENTS.md`：§3 全量耗时 + 冒烟指针
- `PROJECT_CONTEXT.md`：父 POM 示例版本 1.6.9；58 份 md
- `scripts/release-check.sh`：头注释补第 6 步、时间估计、`--help` 行范围
- `.github/workflows/ci.yml`：头注释补 `mutation` / `deps` 两个 job
- `docs/docker/Dockerfile`：Boot 4 / Java 25 版（tools 分层、lib 布局、空 snapshot 层兜底）
- `docs/docker/Docker.md`：换成当前可用的构建/运行示例（asura-basic:8174）
- `docs/docker/docker-mysql.md`：端口映射、镜像固定 8.4、容器名、去掉 native_password
- `docs/arthas/arthas.md`：历史横幅 + 改指 `asura-arthas`（8091）与其真实类名

### 4.6.327 启动冒烟接进 CI：只在发版那档跑，等于一年跑十几次

**问题**

4.6.325 把冒烟做出来了，但当时只挂在 `release-check.sh` 第 6 步——那一档是"打 tag 才跑"的 2 小时闸门。
于是"测试全绿、包起不来"这类问题，实际发现窗口是"发版那一刻"，而发版前一轮通常是几百个文件一起动，
真红了也很难判断是哪次改动引入的。冒烟本来就是分钟级的东西，不该只在最贵的那一档出现。

**修法**

1. `full` job 里加一步"启动冒烟"，位置在覆盖率基线之后、上传报告之前：`verify -Pintegration -Pcoverage`
   已经把 jar 产出来了，**零额外构建成本**，CI 实测只多 2.5 分钟（本机约 4 分钟）。
2. `set -o pipefail` + `tee`：`| tee` 默认会把退出码吃掉，不写 pipefail 就等于"失败也不红"。
3. job 名从"全量验证（单测 + 集成测试 + 覆盖率）"改成"…+ 启动冒烟"，summary 里多一段
   `### 启动冒烟（21 个模块起得来）` 附最后 30 行。
4. 不新开 job：新开一个就得重新 checkout + 装 JDK + 重新构建 60 分钟才有 jar，纯浪费。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 本地全量冒烟 | **21/21 PASS**，日志 `✓ 21 个模块全部起得来` |
| 反向证据 | 上一轮 `smoke-start.sh asura-consul` → exit 1；本步靠 pipefail 把这个退出码透出去 |
| 统计模式 | `grep -c ' PASS '` 对 PASS 行返回 1、对汇总行 `PASS 21 / FAIL 0` 返回 0（不会重复计数） |
| YAML | `yaml.safe_load` 通过；`full` job 12 步，冒烟排第 9 |
| 自检 | `check-script-safety.sh --strict` 24 个脚本通过；`check-doc-numbers.sh` 0 处 |
| CI | run `52701308016`：`full` job 13 步全 success，第 10 步"启动冒烟" **2.5 分钟**（同 job 的 verify 58.6 分钟）；整轮四个 job 全绿 |

**改动文件**

- `.github/workflows/ci.yml`：`full` job 加"启动冒烟"步骤、job 名与 timeout 注释同步
- `TESTING.md`：第 12 节"它和发版闸门的关系"改成"和发版闸门、CI 的关系"（两处都跑、同一份 baseline）
- `README.md`：CI 表 `full` 行补冒烟
- `AGENTS.md`：第 7 节末说明 CI 每次 push 也跑；第 8 节第 5 条补 `deps` job 与冒烟

### 4.6.328 版本号一致性：发版要手工改 130 多个文件，没有任何一条命令会查它

**问题**

发版第 2 步是批改版本号：根 pom 与 75 个子模块的 `<parent><version>`，加上 58 份 md 里的 jar 名与
"当前版本"声明，一次动 130 多个文件。改错不会让构建变红，只会让**读者照抄的命令指向不存在的文件**。
26 个脚本里没有任何一个查这件事，于是漏改一直活着：

- `asura-auto-configuration/README.md`：`asura-auto-configuration-1.6.0-exec.jar`（版本已到 1.6.10）
- `asura-admin/README.md`：`asura-admin-1.6.0-client.jar`（同上）

两处漏在同一类形态上：批量 sed 只匹配 `-<版本>-SNAPSHOT.jar`，而这两个是**带 classifier 的
`-exec.jar` / `-client.jar`**。同一份发版清单里"主体 jar"被改到了、"旁路可执行包"没改到，
这种漏法靠人眼逐行看 README 的概率极低。

**修法**

1. 新增 `scripts/check-version-consistency.sh`，真值只有一个：根 pom 的 `<version>`。查四类：
   模块 pom 的 `<parent><version>`（模块自声明 `<version>` 时一并查）、文档里
   `asura-xxx-<版本>(-exec|-client)?.jar` 的版本段、`版本 \`x.y.z\`` 这种"当前版本"声明、
   以及任何 `x.y.z-SNAPSHOT` 字面量。XML 用 `ElementTree` 解析而非正则，避免 `<parent>` 与
   模块自身 `<version>` 混淆。
2. 历史记录整文件跳过：`MODULE_REVIEW.md`（条目只增不改）、`docs/history/**`、`docs/testing/MODULE-NOTES.md`。
   `tag \`v1.6.9\`` 这类"上一版发布"按**片段**遮掉而不是整行跳过——第一版写成整行 `continue`，
   结果 README 第 8 行"版本 `1.6.10`（上一版发布为 tag `v1.6.9`）"两句话在同一行，
   这条"当前版本"声明从此永远查不到，是反向验证时才发现的。
3. 接进体检作**第 13 项**（原"测试卫生"顺延第 14，联网的"依赖最新版"顺延第 15）；发版闸门第 5 步
   本来就跑 `healthcheck.sh --all`，所以 `release-check.sh` 不新增步骤即可覆盖发版场景。
4. `healthcheck-report.sh` 的结论原先写死 `PASS 13 / FAIL 0`、清单也是手抄的一份。加项之后这份
   "快照"还会继续说 13——同一事实存了三处。改成**实跑 `healthcheck.sh --all` 再取结论**，
   顺带解决"体检红了报告还说全绿"的隐患。
5. `healthcheck.sh --help` 的 `sed -n '2,32p'` 换成 `awk` 打到 `set -uo pipefail` 为止：
   头部注释多一行就会截断，和 4.6.326 在 `release-check.sh` 里修的是同一个坑。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 首次扫描 | 命中 2 处（两处 classifier jar 名），修完转绿 |
| 反向①：README 当前版本行回落 1.6.9 | `✗ README.md:8："当前版本"声明 ≠ 根版本`，exit 1 |
| 反向②：模块 pom 父版本改 1.6.9 | `✗ asura-kafka/pom.xml <parent><version>`，exit 1 |
| 反向③：`-client.jar` 名改回 1.6.0 | `✗ asura-admin/README.md:30`，exit 1 |
| 反向④：任意 md 里塞 `1.6.9-SNAPSHOT` | `✗ PROJECT_CONTEXT.md:115：残留别的 SNAPSHOT 版本`，exit 1 |
| 恢复后 | `✓ 版本一致`，exit 0；75 个 pom + 全仓 md 全对齐 |
| 全仓体检 | **PASS 14 / FAIL 0**，28s |
| 脚本自检 | `check-script-safety.sh`：**25 个脚本**语法与裸变量检查全过 |
| 体检总表 | `healthcheck-report.sh` 重生成，结论 `PASS 14 / FAIL 0`（39s，其中 28s 是实跑体检） |

**改动文件**

- `scripts/check-version-consistency.sh`（新增）：四类判定 + 历史白名单 + `--strict`
- `scripts/healthcheck.sh`：接入第 13 项、单模块分支加 `版本一致[全仓项]`、13→14 项、`--help` 去行号硬编码
- `scripts/healthcheck-report.sh`：加"版本一致"行、结论与"14 项体检（全仓）"改为实跑派生
- `asura-auto-configuration/README.md`、`asura-admin/README.md`：jar 名改回 `1.6.10`
- `TESTING.md`：§10 改 14 项、新增第 13 项与两段成因说明、§6.5/§7/§11 的 13 项口径同步
- `AGENTS.md`：§3"L1 十四项"、`PASS 14 / FAIL 0`
- `HEALTHCHECK.md`：生成物，重跑 `healthcheck-report.sh`

### 4.6.329 体检项数写在 5 个地方：加第 13 项时全靠手改

**问题**

4.6.328 加"版本一致"这一项，改完脚本要同步把"13 项"改成"14 项"，一共动了 5 处：
`healthcheck.sh` 的表头与头注释、`TESTING.md` 里 7 句话、`AGENTS.md` 的"L1 十四项"、
`healthcheck-report.sh` 的固定文案、`HEALTHCHECK.md` 生成物。这不是"这次麻烦了一下"，
是**每次加项都会重演一遍**，而漏一处的后果是文档与实跑不一致，
最坏情况是"文档说 13 项全 PASS、实际跑了 14 项还带着一个红的"。

`healthcheck-report.sh` 更能说明问题：它的结论原先直接写死 `PASS 13 / FAIL 0`，
加项之后它照样输出 13；甚至体检本身红了，这份"快照"也照样说全绿。

**修法**

1. `healthcheck.sh` 不再写死项数：表头只输出"全仓静态体检"，汇总行打印
   `PASS ${PASS} / FAIL ${FAIL}（共 $((PASS + FAIL)) 项）`——项数就是实际记录条数。
2. `healthcheck-report.sh` 的项数与结论都从**实跑输出**里取
   （`PASS n / FAIL m`、`共 N 项`），"第 N+1 项依赖最新版"也据此生成，不再自己维护一份。
3. `check-doc-numbers.sh` 增加第 4 个维度：真值 = `healthcheck.sh` 全仓分支里真正会跑的
   `run_check` 条数（`--with-deps` 那条不计），与 `TESTING.md`（7 处）、`AGENTS.md`（2 处）、
   `HEALTHCHECK.md`（3 处）共 12 处"N 项"口径逐一比对；口径找不到（措辞被改写）时打印
   `⚠ 没找到口径` 清单，避免"改了措辞导致永远不被校验"。
4. `AGENTS.md` 的"L1 十四项"改阿拉伯数字"L1 14 项"——中文数字没法机器校验。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 正常态 | `体检项数口径：healthcheck.sh 全仓分支实际 14 项；文档里 12 处口径已核对`，exit 0 |
| 反向A：脚本里加一条 `run_check`、文档不改 | 12 处逐条点名（`TESTING.md:848/856/998/999/1026/1043/1066`、`AGENTS.md:48/52`、`HEALTHCHECK.md:5/9/165`），`实际 15 项` |
| 反向B：只把 `TESTING.md` 的"全仓 14 项"改成 13 | `TESTING.md:998 怎么跑：全仓写 13 项，healthcheck.sh 实际 14 项`，**exit 1** |
| 踩坑记录 | 解析器第一版取到了文件里第一个 `if [[ -z "$MODULE" ]]`（那是表头块，不含 `run_check`），算出 0 项、12 处全报；改成"取 `run_check` 最多的块"后正确 |
| 踩坑记录 | 汇总行写 `$FAIL（共…` 时被 bash 当成变量名 `FAIL（共`，`set -u` 直接报 unbound——正是 `check-script-safety.sh` 查的"裸变量紧贴非 ASCII"，改成 `${FAIL}` |
| 全仓体检 | `PASS 14 / FAIL 0（共 14 项）`，49s |
| 体检总表 | 重生成后仍是 `PASS 14 / FAIL 0`、`## 一、14 项体检`，但这次是**派生**出来的 |
| 脚本自检 | `check-script-safety.sh`：25 个脚本全过；`check-doc-numbers.sh`：问题 0 处 |

**改动文件**

- `scripts/check-doc-numbers.sh`：新增 `healthcheck_item_count()` / `check_healthcheck_items()` 与第 4 个维度，12 处口径表 `HC_PATTERNS`
- `scripts/healthcheck.sh`：表头去项数、汇总行打印实际项数
- `scripts/healthcheck-report.sh`：项数与结论改为实跑派生
- `TESTING.md`：§10 补"体检项数怎么被校验"一段（含反向示例）
- `AGENTS.md`：`L1 十四项` → `L1 14 项`
- `HEALTHCHECK.md`：生成物，重跑 `healthcheck-report.sh`

### 4.6.330 配置键写成"没人读"也不会报错：Boot 对未知键默认忽略

**问题**

`@ConfigurationProperties` 的未知键在 Spring Boot 里**默认被忽略**，只有显式
`ignoreUnknownFields = false` 才在启动时报错。于是把 `asura.lock.lease-time-seconds` 写成
`lease-time-second`，应用的启动、测试、启动冒烟全都正常，配置**永远不生效**：
读者改了 yml 看不到任何变化，唯一的信号是"感觉行为不对"。这和第 15 项要防的东西同一族——
不是代码错了，而是代码根本没看到这段配置。

全仓 `asura.*` 配置键 76 个（叶子 51 个），此前没有任何脚本核对它们是否真的被读。

**修法**

1. 新增 `scripts/check-config-keys.sh`：只查本仓库命名空间 `asura.*`，只查**叶子键**
   （`asura.task` 这类父级在 Spring 眼里不是配置项）。判"有消费者"要满足其一：
   `${键}` / `${键:默认值}` 占位符、`"键"` 字面引用（`environment.getProperty(...)`、
   `@ConditionalOnProperty(name=...)`）、命中某个 `@ConfigurationProperties(prefix=...)`。
2. 自检必须做：`asura.*` 叶子少于 `MIN_KEYS=10`、或扫不到任何 main java → 直接报错。
   否则 yml 目录结构一变，脚本会"永远全部通过"——这类守门脚本最危险的失效方式就是静默。
3. 接进体检作**第 15 项**（联网的"依赖最新版"顺延第 16 项）。

**踩坑（都是反向验证逼出来的）**

- 第一版用 `key in blob` 判消费，`asura.task.worker`（拼错）是 `asura.task.workers` 的**前缀子串**，
  被判成"有人读"；改整词后才发现更大的问题：`asura.task.workers` 出现在异常文案
  `"asura.task.workers 必须大于 0"` 里，于是**把消费方删掉都发现不了**。
  最终只认 `${...}` 占位符与 `"键"` 字面量两种引用形态。
- 收紧之后正常态冒出 5 处假问题（`asura.graphql`、`asura.graphql.cors`、`asura.redisson`、
  `asura.skywalking`、`asura.task`），逐个核对发现全是父级容器键——补"只查叶子"才归零。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 正常态 | `51 个 asura.* 叶子配置键都有消费者`，exit 0（扫描 1363 个 main java、36 个前缀、568 个 yml 键） |
| 反向A：把 `@Value` 的键改成 `${asura.task.size:2}` | `✗ asura-redisson/src/main/resources/application.yml:13 配置键 asura.task.workers 没有消费者`，exit 1 |
| 反向B：yml 里 `workers` 拼成 `worker` | 同一条路径点名 `asura.task.worker`，exit 1 |
| 反向C：`asura` 块内新增 `ghost-flag: true` | 点名 `asura.task.ghost-flag`，exit 1 |
| 反向D：把 `NAMESPACE` 改成 `asurax`（模拟扫描失效） | `✗ asurax.* 键只有 0 个（下限 10），扫描大概率失效`，exit 1 |
| 全仓体检 | **PASS 15 / FAIL 0（共 15 项）**，26~29s |
| 脚本自检 | `check-script-safety.sh`：**26 个脚本**全过 |
| 项数口径 | `check-doc-numbers.sh`：15 项、12 处口径已核对、问题 0 处（加项后它先报红、照单改完转绿，一次走通） |

**改动文件**

- `scripts/check-config-keys.sh`（新增）：叶子键消费判定 + 自检下限 + `--strict`
- `scripts/healthcheck.sh`：接入第 15 项、单模块加 `配置键消费[全仓项]`、14→15 项与第 16 项口径
- `scripts/check-doc-numbers.sh`：§11 那句的匹配模式放宽成 `等 N 项 |`（原模式写死了中间那几个检查名，加项就失配）
- `TESTING.md`：§10 表格加第 15 项、补成因与"加新项的固定动作"（含生成物要跑两遍的原因）
- `AGENTS.md`：`L1 15 项`、`PASS 15 / FAIL 0`
- `HEALTHCHECK.md`：生成物，跑两遍 `healthcheck-report.sh`

### 4.6.331 基线是"按模块名查表"的：模块一改名，棘轮就静默失效

**问题**

覆盖率与变异测试的棘轮都按模块名查基线：

```bash
BASE=$(awk -F'\t' -v m="$MOD" '$1 == m {print $2; exit}' "$BASELINE")
if [ -n "$BASE" ] && ...   # 查不到 → BASE 为空 → 退步校验整段跳过
```

查不到**不报错**，只是退回 80% 及格线。于是模块改名或合并之后
（本仓做过 `postgres` 改名、netty 三合一、redisson 合并、分库分表合并），
旧名字那行成了永远读不到的孤儿：分数掉下来没人报，而基线文件里还留着那个名字，
看起来"有基线"，比没写更容易让人放心。`coverage-summary.sh --check-baseline` 是同一套查表逻辑。

这类问题和测试无关，`mvn verify` 永远绿；只有"有人刚好去数一下名字对不对"才会发现。

**修法**

新增 `scripts/check-baseline-modules.sh`：真值 = 根 pom 的 `<module>` 列表，查三件事。

1. 五个基线文件（`coverage-baseline` / `mutation-baseline` / `mutation-equivalents` /
   `smoke-baseline` / `test-hygiene-baseline`）里的模块名必须都在根 pom 里。
2. 有 `src/main/java` 的模块必须都在 `coverage-baseline.txt` 里（否则它没有覆盖率门槛）。
3. 自检：根 pom 模块数低于 60 → 直接报错（否则 pom 结构一变，脚本会永远通过）。

接进体检作**第 16 项**（联网的"依赖最新版"顺延第 17 项）。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 正常态 | 模块 75 个、有 main 代码 71 个；覆盖率 71 条、变异 67 条、等价变异 96 条、冒烟 21 条，**孤儿全 0**，exit 0 |
| 反向A：把覆盖率基线的 `asura-netty` 改成 `asura-netty-old` | 报 2 处（孤儿 `asura-netty-old` + `asura-netty` 缺基线），exit 1 |
| 反向B：删掉 `asura-kafka` 的覆盖率基线 | `✗ asura-kafka 有 main 代码但不在 coverage-baseline.txt`，exit 1 |
| 第一版反向B 失败的原因 | 用 `grep -v "^asura-kafka "`（空格）删不掉 tab 分隔的行，实际没删任何东西——不是脚本的问题，是验证手法错了，改用 python 按 `\t` 删才真正生效 |
| 全仓体检 | **PASS 16 / FAIL 0（共 16 项）**，31s |
| 项数口径 | `check-doc-numbers.sh` 先点名 12 处旧数字，照单改完转绿：16 项、12 处口径已核对、问题 0 处 |
| 脚本自检 | `check-script-safety.sh`：**27 个脚本**全过 |

**改动文件**

- `scripts/check-baseline-modules.sh`（新增）：五个基线文件的孤儿 + 覆盖率覆盖缺口 + 模块数下限自检
- `scripts/healthcheck.sh`：接入第 16 项、单模块加 `基线对齐[全仓项]`、15→16 项与第 17 项口径
- `TESTING.md`：§10 表格加第 16 项、§6/§7/§11 口径同步
- `AGENTS.md`：`L1 16 项`、`PASS 16 / FAIL 0`
- `HEALTHCHECK.md`：生成物，跑两遍 `healthcheck-report.sh`

### 4.6.332 16 项静态体检只有 4 项在 CI 跑：守门只守本地

**问题**

`structure` job 里只有两步：`mvn -B -ntp -N -DskipTests verify`（根 pom 的 verify 阶段绑了
包结构 / 端口对账 / BOM 覆盖 / 空壳测试四项）和 `check-script-safety.sh`。
而 `healthcheck.sh --all` 已经是 **16 项**——错误信封、控制器 4xx、框架文案、骨架包、
Jackson 代际、H2 残留、文档数字、版本一致、配置键消费、基线对齐、测试卫生这些
**从来没有在 CI 里跑过**。

后果很具体：守门规则只在"人记得跑"的时候生效。push 前忘了 `./scripts/healthcheck.sh --all`，
CI 照样四个 job 全绿；而 `AGENTS.md` 第 3 节把它写成"改完必须过"的硬要求——
规则与执行是两件事。

**修法**

1. `structure` job 加一步"全仓静态体检"：`./scripts/healthcheck.sh --all`。
   纯文本扫描、不起容器、不联网（依赖巡检是独立的 `deps` job，所以**不加** `--with-deps`，
   避免 runner 出口 IP 被 Central 限流时把整张体检表判红）。
2. job 名从"结构检查（骨架包 / 端口 / BOM 覆盖 / 空壳）"改为"结构检查（全仓静态体检）"——
   原名只说四项，已经名不副实。
3. 步骤名**不带数字**（"全仓静态体检"而不是"全仓静态体检（16 项）"）：数字写进 CI 又是一份
   会漂移的副本，4.6.329 刚把这类副本清过一次，不在这里再造一个。
4. 耗时可控：本机 28 秒；`structure` job 的 `timeout-minutes: 15` 不需要动。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 本地按 CI 顺序复现三步 | `mvn -N -DskipTests verify` → BUILD SUCCESS（4.8s）；`check-script-safety.sh --strict` → 27 个脚本全过；`healthcheck.sh --all` → **PASS 16 / FAIL 0**（28s） |
| YAML | `yaml.safe_load` 通过；job 列表仍是 `deps / structure / mutation / full`；`structure` 5 步（checkout、镜像、setup-java、结构检查、脚本自检、全仓静态体检） |
| 失败传导 | `healthcheck.sh` 有 FAIL 时本来就 `exit 1`（4.6.329 之前观察过 `PASS 14 / FAIL 1`），step 会直接红，不需要额外包装 |

**改动文件**

- `.github/workflows/ci.yml`：`structure` job 加"全仓静态体检"步骤、job 名改为"结构检查（全仓静态体检）"、注释写明为什么只有 4 项在跑时要补这一步
- `README.md`：CI 表 `structure` 行改为"全仓静态体检（含根 pom 的四项结构检查 + 脚本自检）"
- `TESTING.md`：§11 第 5 步补"CI 的 `structure` job 也跑这一条（不带 `--with-deps`）"
- `AGENTS.md`：§7 末补"CI 的 `structure` job 每次 push 也跑 `healthcheck.sh --all`"

### 4.6.333 文档里的脚本命令传了脚本不认的参数（命令跑得通，闸门没打开）

**问题**

`TESTING.md` 第 16 条让跑 `./scripts/check-framework-titles.sh --strict`。那个脚本只认
`--lenient`（从 2026-12 第六轮起默认就是严格模式，头注释里写着"不要提交带 --lenient 的调用"）。
`--strict` 落在 `$1` 上，脚本的判断是 `[ "${1:-}" = "--lenient" ] && strict=0`，不匹配，安静地按严格跑。

**bash 不校验未知参数**，所以这条命令跑完了、退出码 0、输出"严格模式：是"——看起来完全正常。
失效形态是：文档承诺了一个参数，脚本没有这个参数；如果哪天有人把默认值改成 `--strict` 才严格，
这条命令就会静默降级，而没有任何东西会红。

全仓 134 处 `scripts/*.sh` 调用点，此前没有一处被核对过参数。文档是给人照抄的，
照抄的命令必须能跑出它宣称的效果。

**修法**

1. 新增 `scripts/check-doc-script-args.sh`：扫全仓 `.md`（排除 `docs/history` 归档）里的
   `scripts/<名字>.sh` 调用，两件事——**脚本必须存在**；调用片段里出现的 `--flag`
   **必须在该脚本正文里出现过**（带值参数 `--show 5` 只看 flag 名，不看取值）。
   片段边界取到行尾、遇到反引号或 `|` 截断，避免把后一句的参数算到前一条命令上。
2. 自检两条：`scripts/` 下脚本少于 10 个、或解析到的调用点少于 50 处，一律报错退出。
   否则正文读取路径一变，脚本会永远"全部通过"——和 4.6.330 的 `MIN_KEYS` 是同一个理由。
3. 修文档那处：`check-framework-titles.sh` 去掉 `--strict`，并写明"默认就是严格模式，
   没有 `--strict`；现场排查才用 `--lenient`"。
4. 接入体检第 17 项（"依赖最新版"从第 17 顺延为第 18，仍是 `--with-deps` 单独开关）。

写的时候自己被自己抓了一次：新加的成因说明段落里为了举反例，原样写了
`./scripts/check-framework-titles.sh --strict`，第 17 项立刻判红（调用点从 134 变 135）。
改成不带 `./scripts/` 前缀的反例写法。这说明判定是"照文档抄就会命中"，不是纸面规则。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 首次运行 | 134 处调用，报出 1 处：`./TESTING.md:180 传了 check-framework-titles.sh 不认的参数 --strict` |
| 修文档后 | 134 处调用，0 处不符，exit 0 |
| 反向 A：文档传脚本不认的参数（`check-test-hygiene.sh --nonsense`） | exit 1，报 `TESTING.md:1279 传了 … 不认的参数 --nonsense` |
| 反向 B：文档引用不存在的脚本（`check-ghost-script.sh`） | exit 1，报 `调用了不存在的脚本 scripts/check-ghost-script.sh` |
| 反向 C：把文档里 `healthcheck.sh --all` 改成 `--everything` | exit 1，报 `TESTING.md:221 传了 healthcheck.sh 不认的参数 --everything` |
| 反向 D：`MIN_CALLS` 假想抬到 999（模拟解析失效） | exit 1，报 `只解析到 134 处 scripts 调用（下限 999）` |
| 全仓体检 | `PASS 17 / FAIL 0（共 17 项）`，31 秒 |
| 脚本自检 | `check-script-safety.sh`：28 个脚本全过（新脚本首版有一处裸变量紧贴中文，被它抓出后改成 `${arg}`） |

**改动文件**

- `scripts/check-doc-script-args.sh`（新增）
- `scripts/healthcheck.sh`：全仓第 17 项"文档脚本参数"、单模块分支加 `文档脚本参数[全仓项]`、注释不再写死项数
- `TESTING.md`：§10 标题/小标题改 17 项、表格新增第 17 行、新增该脚本的成因说明、§6/§11 等 7 处项数口径、第 16 条去掉假参数
- `AGENTS.md`：§3 两处 16 → 17（`L1 17 项`、`PASS 17 / FAIL 0`）
- `HEALTHCHECK.md`：生成物，重生成两遍到 `PASS 17 / FAIL 0`

### 4.6.334 测试类名不在 surefire/failsafe 拾取范围内：写了永远不跑

**问题**

Maven 跑不跑一个测试类，只看**文件名**匹不匹配插件配置的 `includes`/`excludes`，与类里写了什么无关。
本仓库根 pom 的配置是：

- `maven-surefire-plugin`：`<excludes><exclude>**/*IT.java</exclude></excludes>`（includes 走默认四条）
- `maven-failsafe-plugin`（`integration` profile）：`<includes><include>**/*IT.java</include></includes>`

第二条是**覆盖**默认值。failsafe 默认认三个模式（`**/IT*.java`、`**/*IT.java`、`**/*ITCase.java`），
写死成一个之后，`ITRedisIT.java`……不，是 `ITFoo.java`、`FooITCase.java` 这类名字**再也不会被执行**。
同理 surefire 侧写 `OrderSpec.java`、`OrderCheck.java` 也是白写。

失效形态最难查：编译通过、`Tests run:` 总数不变、四个 job 全绿、覆盖率基线也没掉、
`check-doc-numbers.sh` 核对的测试条数一个不少——因为报告里根本不会有这个类的名字。
人以为"这个分支有测试"，其实那 200 行一个字节都没执行过。

**修法**

新增 `scripts/check-test-discovery.sh`：

1. **不复刻硬编码**。从根 pom 解析 surefire 的 `includes`/`excludes` 与 failsafe 的 `includes`，
   解析不到就按 Maven 默认值；某个模块 pom 自己声明了 `includes` 就按该模块的（模块级覆盖）。
   这样哪天有人给 surefire 加 `**/*Spec.java`，脚本自动跟着认，不会误报。
2. 逐个测试源文件（`src/test/java` 下带 `@Test`/`@ParameterizedTest`/`@RepeatedTest`/`@TestFactory`
   的），按 Maven 通配规则（`**/` → 任意级目录、`*` → 不含 `/` 的任意串）匹配，
   两边都不命中即报"永远不会执行"。
3. 自检两条：根 pom 解析不到 `maven-surefire-plugin`（或 XML 坏了）、或扫到的测试源文件少于 500 个，
   一律报错退出。

接入体检第 18 项（"依赖最新版"从第 18 顺延为第 19，仍是 `--with-deps` 单独开关）。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 首次运行 | 1008 个测试类**全部**判为不匹配 → 自己的通配转换有 bug（`.replace('*', ...)` 把刚生成的 `(?:.*/)?` 里的星号也吃了），改逐字符转换后 **0 处** |
| 现状 | 1038 个测试源文件、1008 个带测试注解，全部命中拾取范围，exit 0 |
| 反向 A：造 `common/tmpchk/FooSpec.java`（带 `@Test`） | exit 1，点名该文件 |
| 反向 B：造 `common/tmpchk/ITFoo.java`（failsafe 已不认 `IT*`） | exit 1，点名该文件 |
| 反向 C：把根 pom 里 `maven-surefire-plugin` 改名（模拟解析失效） | exit 1，报"解析不到 maven-surefire-plugin，判定依据不成立" |
| 反向 D：扫描下限抬到 99999 | exit 1，报"只扫到 1038 个测试源文件（下限 500）" |
| 全仓体检 | `PASS 18 / FAIL 0（共 18 项）`，30 秒 |

**踩到的一坑（为什么这条本该早发现）**

4.6.333 单独推上去时，CI 的 `structure` job 红了——红的正是它自己：条目正文引用了当时的反例命令，
被 `check-doc-script-args.sh` 判中。本地当时"绿"，是因为工作区里已经躺着这条的修正（跳过台账），
而**提交里的版本没有**。而且当时用 `healthcheck.sh --all | grep "PASS 17"` 看结果，
失败时 grep 无输出、被我读成"没有输出=正常"——把失败信号过滤掉了。
结论：`healthcheck.sh --all` 的结论要在**干净检出**里拿（`git worktree add /tmp/x <sha>`），
并且不要用 `grep` 收窄它的汇总行。这条已写进 `AGENTS.md` 第 3 节。

顺带修了 4.6.333 引入的一处自伤：`check-doc-script-args.sh` 判红了 `MODULE_REVIEW.md`
——4.6.333 的条目正文里引用了当时的反例命令（含 `check-ghost-script.sh`）。
台账是只增不改的历史记录，整文件跳过（与 `check-version-consistency.sh` 的做法一致），
调用点从 134 降到 104，仍高于 `MIN_CALLS=50`。改完复跑一条 README 反例仍能变红。

**改动文件**

- `scripts/check-test-discovery.sh`（新增）
- `scripts/check-doc-script-args.sh`：跳过 `MODULE_REVIEW.md`
- `scripts/healthcheck.sh`：全仓第 18 项"测试可发现"、单模块分支加 `测试可发现[全仓项]`
- `TESTING.md`：§10 标题/小标题改 18 项、表格新增第 18 行、新增该脚本的成因说明（含"failsafe 覆盖默认值"这条）、7 处项数口径
- `AGENTS.md`：§3 两处 17 → 18
- `HEALTHCHECK.md`：生成物，重生成两遍到 `PASS 18 / FAIL 0`

### 4.6.335 守门器自己没人守：脚本写了不跑、体检项只加了一边

**问题**

前 18 项校验的是代码、文档、测试，而**体检器本身**靠三条人工约定活着：

1. `scripts/*.sh` 每个都要被某个入口调用（`healthcheck.sh` / `release-check.sh` / `it-check.sh` /
   `ci.yml` / 其它脚本）；
2. `healthcheck.sh` 的全仓分支与单模块分支要跑同一批项（新增一项时两处都要加）；
3. `ci.yml` 里 `run:` 引用的脚本要存在。

这三条漏掉的后果**不是变红，而是看起来更绿**：

- 写完 `check-xxx.sh` 忘了接入 → 脚本永远不被执行，体检照样 `PASS 19 / FAIL 0`；
- 只往全仓分支加 `run_check` → `./scripts/healthcheck.sh <模块>` 少跑一项，也照样打印
  `PASS n / FAIL 0`，单模块验收标准里那句"19 项全 PASS"就成了空话；
- `ci.yml` 引用的脚本被改名 → 红在与改动无关的地方，排查要从 workflow 一路翻回脚本。

本轮加第 17、18 项时，两处 `run_check` 都是我手动加的，全靠记性——这正是该被机器守的东西。

**修法**

新增 `scripts/check-guardrail-integrity.sh`，三条判定：

- **A 孤儿脚本**：`scripts/*.sh`（除三个入口）必须出现在某个入口文件或其它脚本正文里，否则报
  "写了不跑"。
- **B 两分支一致**：解析 `healthcheck.sh` 里那组 `run_check`，把项名去掉 `[全仓项]` 标签、
  `NO_TEST` 变体归一，比较两个分支的项集合；唯一允许的差集是"依赖最新版"（只挂在 `--with-deps` 下）。
  两个方向都查：只加全仓、只加单模块，分别点名。
- **C CI 可达**：`ci.yml` 里出现的 `scripts/*.sh` 都必须存在。

自检三条：`scripts/` 下脚本少于 10 个、分支解析出的项少于 5 个、`ci.yml` 里找不到任何脚本引用，
一律报错退出。

解析本身踩了一个坑，和 4.6.329 同一个：`healthcheck.sh` 里有**两个** `if [[ -z "$MODULE" ]]` 块，
第一个只打印标题、第二个才是 `run_check` 列表。首版取第一个，解析出 0 项、自检直接报错；
改成"遍历所有同名块，取全仓段 `run_check` 条数最多的那一组"。

接入体检第 19 项（"依赖最新版"从第 19 顺延为第 20，仍是 `--with-deps` 单独开关）。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 首次运行 | 自检失败：全仓分支 0 项、单模块分支 0 项（取错了 `if` 块）→ 改解析后通过 |
| 现状 | 30 个脚本全部有入口；全仓分支 20 条 `run_check` / 单模块 19 条一一对应；`ci.yml` 引用 7 个脚本全部存在 |
| 反向 A：造 `scripts/check-nobody-uses.sh` | exit 1，"没被任何入口调用" |
| 反向 B：全仓分支加一行 `run_check "幽灵项"`、单模块不加 | exit 1，"体检项「幽灵项」只加了全仓分支，单模块分支缺" |
| 反向 C：`ci.yml` 加一步 `./scripts/check-ghost-2.sh` | exit 1，"ci.yml 引用了不存在的脚本" |
| 反向 D：分支解析下限抬到 99 | exit 1，报"全仓分支 19 项、单模块分支 18 项，解析规则可能失效了" |
| 全仓体检 | `PASS 19 / FAIL 0（共 19 项）`，34 秒 |
| 脚本自检 | `check-script-safety.sh`：30 个脚本全过；`check-doc-script-args.sh`：105 处调用全部被支持 |

**改动文件**

- `scripts/check-guardrail-integrity.sh`（新增）
- `scripts/healthcheck.sh`：全仓第 19 项"守门完整性"、单模块分支加 `守门完整性[全仓项]`
- `TESTING.md`：§10 标题/小标题改 19 项、表格新增第 19 行、新增该脚本的成因说明、7 处项数口径
- `AGENTS.md`：§3 两处 18 → 19
- `HEALTHCHECK.md`：生成物，重生成两遍到 `PASS 19 / FAIL 0`

### 4.6.336 文档测试条数：CI 上一直在空转，还打印"一致"

**问题**

第 12 项（`check-doc-numbers.sh`）比对的是"README 写的 N 条测试 vs 实际报告里的 N 条"，
它的判定前提是**报告存在**：没有报告就落到"未跑测试"的 SKIP 分支，不算问题。

而 CI 里它只被 `structure` job 的 `healthcheck.sh --all` 跑到，那一步是**干净 checkout**，
一个 `target/` 都没有。实测（`git worktree add --detach` 出来的一棵树）：

```
共 75 个模块：0 个数字已核对，75 个整模块跳过，问题 0 处。
文档数字与实际测试条数一致。            ← 退出码 0
```

也就是说：CI 是唯一对 push/PR 强制的门禁，而"测试条数对不对"这一维在 CI 上从来没比对过一条数字，
还输出一句"一致"。本地能查出漂移，是因为本地 `target/` 里躺着上次跑的报告——**绿的理由不对**。

性质与 4.6.332 那次（12 项静态检查从没在 CI 跑过）同族，但更隐蔽：那次是"没跑"，
这次是"跑了，但前提不成立，于是每一条都跳过，还给了个正结论"。

**修法**

1. `check-doc-numbers.sh` 加 `--require-reports`：有测试源码、README 写了条数、却拿不到
   surefire 报告的模块，逐条记为失败；全仓一个可用报告都没有时，额外报一条
   "测试条数维度整段空转"。只查"单元"这一维——集成报告本来就只有部分模块有 IT 类。
   不带这个开关时行为完全不变（本地没跑测试不该红），所以本地日常用法不受影响。
2. `ci.yml` 的 `full` job 在"集成测试不许静默跳过"之后加一步
   `./scripts/check-doc-numbers.sh --strict --require-reports`：那时 `verify` 刚跑完，
   报告就在各模块 `target/` 下（本仓库 IT 报告也落 surefire-reports）。
3. `README.md` 的 CI 表 `full` 行、`TESTING.md` §10 第 12 项与该段正文补口径。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 干净检出 + `--strict --require-reports`（= CI 改造前该步骤的状态） | 退出码 1，逐条点名 `asura-log` / `asura-shardingsphere` / `asura-sse` / `asura-ssl` / `asura-test` / `asura-webflux` 等"写了条数拿不到报告"的模块 |
| 干净检出 + 不带开关（旧行为） | "文档数字与实际测试条数一致"，退出码 0 —— 同样是那棵树 |
| 本地补跑 `asura-log` 单测（56 条）后带开关 | 退出码 0，`共 75 个模块：55 个数字已核对` |
| 反向 1：`asura-jwt/README.md` 把"纯单元测试 86 条"改成 85 | 输出 `不一致明细：- asura-jwt: README 85 vs 实际 86` |
| 反向 2：删掉 `asura-jwt/target/surefire-reports` | 该模块从"已核对"掉进"整模块跳过"（55 个已核对 / 20 个跳过），`--require-reports` 下点名"README 写了「86 条单元测试」，但拿不到任何 surefire 报告" |
| 全仓体检 | `PASS 19 / FAIL 0（共 19 项）`，42 秒（项数不变，本轮是补已有项的漏洞） |
| 文档脚本参数 | `check-doc-script-args.sh`：106 处调用全部被支持（新增那处 `--require-reports` 在脚本正文里存在） |

**改动文件**

- `scripts/check-doc-numbers.sh`：新增 `--require-reports`（头注释写清"CI 干净 checkout 会空转"）
- `.github/workflows/ci.yml`：`full` job 新增"文档测试条数核对"步骤（排在 `verify` 之后、覆盖率之前）
- `TESTING.md`：§10 第 12 项表格行 + 一段成因说明
- `README.md`：CI 表 `full` 行补上这一步

### 4.6.337 启动冒烟：41 个模块能起却只有 21 个在名单里，剩下 26 个没人解释

**问题**

`scripts/smoke-baseline.txt` 是一份手维护的白名单。`TESTING.md` §12 原话是"现在名单 21 个模块，
不在名单里的分三类"——要 MySQL 的 11 个、要别的中间件的 3 个、库模块 4 个，加起来 18 个，
21 + 18 = 39。可实测一扫：**全仓 67 个模块有 `main` 方法或 `@SpringBootApplication`**。

也就是说有 28 个模块既不在名单里、也没有任何一处解释"它为什么进不去"。它们从来没被 `java -jar`
冒烟过，而名字本身看不出来——`asura-graphql`、`asura-arthas`、`asura-logstash`、`asura-flaw`、
`asura-multi-datasource-transaction`、`asura-neo4j`、`asura-rabbitmq`、`asura-redis-jedis` 这些
**其实是能直接起的**（实测 3~10 秒），却一直躺在"不在名单"里。

失效形态与前面几轮不同：前几轮是"检查跑了但空转"，这次是**清单本身不完整且不可核对**。
后果是新增一个可启动模块（或某个库模块加了 `main` 变成应用）时，没人会想到去动 baseline——
`java -jar` 起不起得来从此无人验证，一直拖到发版当天手试才暴露。同时"要 MySQL"这种口头分类
也拦不住写错模块名：豁免里写一个不存在或已退回库模块的名字，同样永远绿。

**修法**

1. **先摸清底数**：对 67 个可启动模块逐个实测 `smoke-start.sh --timeout 45`。
   结果分三类：41 个能起（其中 20 个原先不在名单）、25 个真缺外部服务、1 个能起但慢（kafka）。
2. `scripts/smoke-baseline.txt`：21 → **41** 个模块（字母序）。新增的 20 个都是"本地没起任何中间件
   也能到 `Started`"的：纯自足 14 个 + 快速懒连接 6 个（`flaw`、`multi-datasource-transaction`、
   `neo4j`、`rabbitmq`、`redis-jedis`、`redis-reactive`）。
3. 新增 `scripts/smoke-exempt.txt`：**26 条**，格式 `模块<TAB>原因码<TAB>实测症状`。
   原因码白名单 16 个（`mysql` / `postgresql` / `redis` / `mongo` / `elasticsearch` / `neo4j` /
   `pulsar` / `rocketmq` / `rabbitmq` / `kafka` / `consul` / `nacos` / `temporal` / `camunda` /
   `flowable` / `slow-start`），**写 `other` 会被判错**——豁免必须说清缺哪一类服务。
   `asura-kafka` 走 `slow-start`：能起，但要等 Kafka admin 重试到超时，实测 **46.58 秒**，
   CI 2 核上接近 90 秒上限，为避免假红不入名单。
4. 新增 `scripts/check-smoke-coverage.sh`，作为体检**第 20 项**接入全仓与单模块（`[全仓项]`）两分支。
   判定四条：A 每个可启动模块必须二选一（baseline 或 exempt，漏一个就点名）；B 两份清单不许有交集；
   C 豁免必须仍然值得豁免（模块存在 + 仍有 `main` 类 + 原因码白名单）；D baseline 条目仍须存在且有
   `main` 类。自检：根 pom `<module>` <60、baseline <20 行、可启动模块 <30 → 直接报错（防解析规则
   失效后"全部通过"）。它只读文件和 pom，不跑 jar，秒级完成。
5. 文档：`TESTING.md` §12 把"三类"表换成"41 个 + 26 条豁免按原因码归类"，并写清"67 = 41 + 26"；
   §11 第 6 步、§6 三档表、§10 项数（19 → 20）、§10 表格新增第 20 行；`AGENTS.md` §3/§8 同步；
   `README.md` CI 表 `full` 行 21 → 41。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 首轮实测 11 个"看起来自足"的模块 | 11/11 PASS（3.4~10.8 秒） |
| 再实测 3 个（`graphql` / `arthas` / `logstash`） | 3/3 PASS（3.4~6.9 秒） |
| 剩下 32 个逐个 `--timeout 45`（`/tmp/smoke-32.log`） | 7 个其实能起（`flaw` 5.77s、`kafka` 46.58s、`multi-datasource-transaction` 5.11s、`neo4j` 9.37s、`rabbitmq` 4.26s、`redis-jedis` 4.11s、`redis-reactive` 4.16s），25 个真失败 |
| 25 个真失败的症状 | `elasticsearch`：`Connection refused` :9200；`redis`：`Unable to connect to Redis`；`redisson`：`redissonCacheService` 建 bean 失败；`ai`：`securityConfig` UnsatisfiedDependency；`consul`：`APPLICATION FAILED TO START`；`mongodb`：`MongoSocketOpenException`；三个 mybatis-plus / `shardingsphere`：`Communications link failure` |
| 全量冒烟（41 个） | **41/41 PASS、退出码 0**，总计约 5 分钟（`/tmp/smoke-all2.log`） |
| 反向 1：把 `asura-mongodb` 的豁免删掉 | 退出码 1：`asura-mongodb：有 main 类 / @SpringBootApplication，但既不在 smoke-baseline.txt，也不在 smoke-exempt.txt——java -jar 起不起得来从此无人验证` |
| 反向 2：豁免里混进 `asura-admin`（已在 baseline） | 退出码 1：`asura-admin：既在 smoke-baseline.txt 里承诺冒烟，又出现在 smoke-exempt.txt 里——二选一` |
| 反向 3：baseline 里加不存在的 `asura-ghost-app` | 退出码 1：`scripts/smoke-baseline.txt:55 名单里的模块 asura-ghost-app 不存在` |
| 反向 4：把豁免原因码改成 `other` | 退出码 1：`asura-mongodb 的原因码「other」不在白名单里`（并列出 16 个可用值） |
| 反向 5：临时移走 `AsuraMongodbApplication.java`（幽灵豁免） | 退出码 1：`asura-mongodb 已经没有 main 类，不再是可启动应用——这条豁免该删` |
| 恢复后 | `可启动模块 67 个：冒烟 41 个，豁免 26 个`，✓ 退出码 0 |
| 全仓体检 | `PASS 20 / FAIL 0`（共 20 项） |

**踩到的坑**

- `smoke-start.sh` 只认根 pom **当前** `version` 的产物。版本刚从 `1.6.10` 切到 `1.6.11-SNAPSHOT`，
  老 21 个模块的 `target/` 里还是旧版本 jar，首轮全量跑出 `PASS 20 / FAIL 21`，失败原因清一色
  "没有当前版本的 jar"（`/tmp/smoke-all.log`）。补跑一次全仓 `mvn -DskipTests package`（44.6 秒）
  后复跑才是 41/41。**教训：切版本号之后、跑冒烟之前，必须先 package 一遍**，否则冒烟的失败
  全是假红。

**改动文件**

- `scripts/smoke-baseline.txt`：21 → 41 个模块，头注释改指向 `smoke-exempt.txt` 与体检第 20 项
- `scripts/smoke-exempt.txt`：新增，26 条（含 13 行头注释写清清单位二选一规则）
- `scripts/check-smoke-coverage.sh`：新增，四条判定 + 三条自检
- `scripts/healthcheck.sh`：全仓分支加第 20 项"冒烟覆盖"，单模块分支加 `冒烟覆盖[全仓项]`
- `TESTING.md`：§10 标题/表格（19 → 20 项，新增第 20 行）、§6 三档表、§11 第 6 步、§12 重写
  "baseline 的规矩"段（41 个 + 26 条豁免归类表 + 为什么必须存在）
- `AGENTS.md`：§3 两处（L1 20 项 / PASS 20）、§8 启动冒烟 41 个模块
- `README.md`：CI 表 `full` 行 21 → 41

### 4.6.338 变异测试分片：漏一片、错个分母，四 job 全绿但一批模块再没跑过

**问题**

变异测试（断言强度）在 CI 上按 3 片并行：

```yaml
matrix:
  shard: ['1/3', '2/3', '3/3']
run: MAVEN_OFFLINE= ./scripts/mutation-check.sh --all --shard "${{ matrix.shard }}" --threads 4
```

分片由脚本按白名单顺序轮转（`idx % n == i-1`）算出来。这里的漏洞**不是算错，而是没人核对配置**：

1. **漏片**：把 matrix 改成 `['1/4','2/4','3/4']`（想加一片）却漏了第 4 片——剩下 1/4 的模块
   从此不跑变异测试。四个 job 全绿、run 全绿、没有任何一处会说"有模块没跑"。
2. **分母不一致**：一片写 `1/3`、另一片写 `2/4`，轮转基数不同，模块重叠或漏掉，同样是绿的。
3. **白名单与基线脱节**：`mutation-check.sh` 的 `MUTATION_MODULES`（67 个）与
   `mutation-baseline.txt`（67 行）必须同一集合。加模块只动一边 → 该模块跑完没有可比基线，
   得分掉下来没人知道；删模块只删基线 → 基线里留一条永远不跑的死条目，同名模块以后回来
   会直接继承旧下限。

性质与 4.6.335（守门器自身没有守护）同族，但这次守的是**CI 并行矩阵的覆盖完整性**：
它出问题时一切表现正常，只有"断言强度"这一维在静默变薄。

**修法**

新增 `scripts/check-mutation-shards.sh`，作为体检**第 21 项**接入全仓与单模块（`[全仓项]`）两分支。
它只读三份文件、不跑 Maven，秒级完成，判定四条：

1. **A 分片规格自洽**：从 `ci.yml` 的 `matrix.shard` 读分片（读不到再退到命令行 `--shard` 字面量），
   要求分母全部相同、分子恰好是 `1..n` 且不重复；
2. **B 轮转并集**：按 `idx % n == i-1` 复刻分配，要求并集等于白名单全集、无重叠、每片非空；
3. **C 白名单 ⊆ 基线**：白名单里的模块必须在 `mutation-baseline.txt` 有得分行；
4. **D 基线 ⊆ 白名单**：基线里的模块必须在白名单里（没有死条目）。

自检三条：`matrix.shard` 一个都解析不到、白名单 <20 个模块、基线数据 <20 行 → 直接报错，
防止 ci.yml 或脚本换了写法之后本检查"全部通过"。白名单解析还额外校验每条都是 `asura-*` 形态：
第一版正则写的是 `^MODULES=\(`，而真实数组名是 `MUTATION_MODULES`，结果吞了半个脚本、
"白名单"解析出 366 条 shell 片段——自检就是为了让这种解析失效当场报错，而不是打印"全部通过"。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 现状 | `白名单 67 个模块；ci.yml 分片 1/3、2/3、3/3；变异基线 67 行` → ✓ 退出码 0 |
| 反向 1：matrix 的 `3/3` 改成 `3/4` | 退出码 1：`ci.yml 的分片分母不一致：1/3、2/3、3/4——轮转基数不同，模块会重叠或漏掉` |
| 反向 2：matrix 里删掉 `3/3` | 退出码 1：`缺少分片：3/3——这些片里的模块不会跑变异测试，而所有 job 都会是绿的`（共 2 条，另一条是轮转并集缺模块） |
| 反向 3：白名单插入 `asura-ghost` | 退出码 1：`asura-ghost：在白名单里要跑变异测试，但 mutation-baseline.txt 没有它的得分行` |
| 反向 4：`mutation-baseline.txt` 追加 `asura-ghost` | 退出码 1：`这条基线永远不会被验证（同名模块以后回来会直接继承旧下限）` |
| 恢复后 | ✓ 退出码 0 |
| 全仓体检 | `PASS 21 / FAIL 0`（共 21 项） |
| 单模块抽查（`asura-jwt --no-test`） | `PASS 21 / FAIL 0`，含 `变异分片[全仓项]` |

**改动文件**

- `scripts/check-mutation-shards.sh`：新增，四条判定 + 三条自检
- `scripts/healthcheck.sh`：全仓分支加第 21 项"变异分片"，单模块分支加 `变异分片[全仓项]`
- `TESTING.md`：§10 标题/表格（20 → 21 项，新增第 21 行）、"为什么要分片"段补一段分片覆盖口径、
  §6 三档表、§11 发版闸门表、§10 三处"怎么跑"、把原"第 21 项依赖最新版"顺延为第 22 项
- `AGENTS.md`：§3 两处（L1 21 项 / PASS 21）
- `README.md`：CI 表 `mutation` 行补一句"分片覆盖由体检第 21 项守着"

### 4.6.339 发版闸门：一行无条件 PASS、一个没有 else 的 if，闸门照样打印"通过"

**问题**

`release-check.sh` 把 8 个步骤串起来，每步用 `if 命令; then record PASS …; else record FAIL …; fi`
记一行结论，最后 `exit $FAILED`。这套写法有三处**平时无人核对**的失效形态：

1. **无条件 PASS**：第 0 步原文是

   ```bash
   JAVA_VER="$("$MVN" -v 2>/dev/null | awk …)"
   record PASS "Java" "${JAVA_VER:-未知}"
   ```

   `mvn` 不可用、或输出解析不到版本时，表格里仍是 `PASS Java 未知`——"环境"这一行永远是绿的。
   下游第 2 步会炸，但汇总表不会指向环境，人只会去翻构建日志。
2. **漏 else**：任一步写成 `if 命令; then record PASS …; fi`，该步失败时汇总表**只是少一行**，
   `FAILED` 仍是 0，闸门打印"发版前回归通过"。这比"不查"更坏：表格看起来每一项都查了。
3. **注释数字漂移**：头注释长期写着"全仓体检 **13** 项""baseline 里 **21** 个模块"，
   而实际早已是 21 项（本轮之后 22 项）和 41 个模块。这份头注释是发版时唯一会被人读的规模说明，
   而 `check-doc-numbers.sh` 只核 TESTING / AGENTS / HEALTHCHECK 的 12 处口径，**不覆盖它**。

**修法**

1. 第 0 步改成 `if [[ -n "$JAVA_VER" ]]; then record PASS … else record FAIL … fi`。
2. 头注释三处数字跟着实物改（22 项静态体检 / 全仓体检 22 项 / baseline 41 个模块）。
3. 新增 `scripts/check-release-gate.sh`，作为体检**第 22 项**接入全仓与单模块（`[全仓项]`）两分支，
   判定四条：
   - A 每条 `record PASS`（排除函数定义与注释行）必须落在 `if` 块内，且该 `if … fi` 之间有 `record FAIL`；
   - B `step "N. …"` 编号从 0 连续不重复，每个 step 到下一个 step 之间至少一条 `record`
     （防"打印了步骤标题但里面什么都没判"）；
   - C 头注释四个数字与实际一致：体检项数（数 `healthcheck.sh` 全仓分支的 `run_check`，不含 `--with-deps`）、
     `smoke-baseline.txt` 行数、`MUTATION_MODULES` 条数；
   - D `record()` 必须置 `FAILED=1`、脚本结尾必须 `exit $FAILED`。
   自检：`record PASS` <8 条、`step` <5 个、任一数字匹配不到 → 直接报错。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 首版跑（未修第 0 步前） | 退出码 1，点名 `release-check.sh:111 record PASS 不在任何 if 块里`（当时第 0 步还没改；改完后该条消失） |
| 现状 | `闸门步骤 9 个（0..8）、record PASS 11 条；真值：体检 22 项 / 冒烟 41 个模块 / 变异白名单 67 个` → ✓ 退出码 0 |
| 第 0 步三分支实测（截出该段单独跑） | 真 `mvn` → `PASS Java 25.0.5`、`FAILED=0`；`/nonexistent/mvn` → `FAIL Java 读不到 Java 版本`、`FAILED=1`；`/usr/bin/true`（输出为空）→ 同样 FAIL、`FAILED=1` |
| 反向 1：删掉覆盖率那步的 `else … record FAIL` | 退出码 1：`第 193 行所在的 if 块（第 191 行起）没有 record FAIL——这一步失败时汇总表少一行，闸门仍判通过` |
| 反向 2：把"体检"的 `record PASS` 挪到 if 外面 | 退出码 1：`record PASS 不在任何 if 块里（无条件记通过）` |
| 反向 3：注释改回"全仓体检 13 项 / baseline 里 21 个模块" | 退出码 1，同时点名两处数字不符 |
| 反向 4：`step "5. 全仓体检"` 改成 6 | 退出码 1：`step 编号不连续或重复：0、1、2、3、4、6、6、7、8` |
| 反向 5：删掉 `record()` 里的 `FAILED=1` | 退出码 1：`record() 没有把 FAILED 置 1——表格里全是 FAIL 也可能退出 0` |
| 恢复后 | ✓ 退出码 0 |
| 全仓体检 | `PASS 22 / FAIL 0`（共 22 项） |

**踩到的坑**

- 首版把 `# … 原来这里无条件 record PASS …` 这行**注释**也当成了一条 `record PASS`，
  报出"第 111 行不在任何 if 块里"。真实文件里注释经常提到 `record PASS` 这种字面量，
  过滤条件必须排除 `#` 开头的行，否则新写的说明会把检查自己弄红。

**改动文件**

- `scripts/release-check.sh`：第 0 步 Java 改为有 `else record FAIL` 的判定；头注释三处数字对齐实物
- `scripts/check-release-gate.sh`：新增，四条判定 + 三条自检
- `scripts/healthcheck.sh`：全仓分支加第 22 项"发版闸门"，单模块分支加 `发版闸门[全仓项]`
- `TESTING.md`：§10 标题/表格（21 → 22 项，新增第 22 行）、"闸门自身也归体检管"一段、§6/§11 口径、
  原"第 22 项依赖最新版"顺延为第 23 项
- `AGENTS.md`：§3 两处（L1 22 项 / PASS 22）

### 4.6.340 脚本参数检查只看了文档，管闸门自己的调用时一次没看

**问题**

4.6.333 建的 `check-doc-script-args.sh` 判的是"命令是假的"：`scripts/<名字>.sh` 后面传的
`--flag` 必须在目标脚本正文里出现过。但它只扫 `.md`。真正**决定要不要判**的调用不在 `.md` 里：

- `healthcheck.sh` 的 22 条 `run_check "名称" <脚本> --strict`——体检每一项到底以什么模式跑；
- `release-check.sh` 的 8 步——发版闸门每一步到底查什么；
- `it-check.sh`、`healthcheck-report.sh`——体检/IT 的口子；
- `ci.yml` 的 7 处 `./scripts/*.sh`——CI 判不判。

这几处传错参数的后果与文档里写错命令同源，但更重：bash 不校验未知参数，多写一个 `--strict`
或把 `--strict` 写成 `--lenient`，脚本照常跑完、退出码 0，**体检项/发版步骤/CI 步骤静默换成
另一个模式**，而人看到的是"这一项 PASS"。文档里那句假命令至少还能被人读到，闸门之间的假参数
连人都读不到。

**修法**

1. `check-doc-script-args.sh` 抽出 `check_call()`（目标脚本必须存在 + 片段内 `--flag` 必须在正文出现过，
   片段到 `|` `;` `` ` `` `>` `)` 为止），文档段改用它，行为不变。
2. 新增第二段扫描：`healthcheck.sh` / `healthcheck-report.sh` / `release-check.sh` / `it-check.sh` /
   `ci.yml`，跳过 `#` 开头注释行；除 `scripts/<名字>.sh` 形态外，额外识别 `healthcheck.sh` 里
   `run_check "名称" <脚本> --flag` 那种**不带路径**的登记行（`$2` 拼进命令，正则抓不到前缀）。
3. 自检：这一侧解析到的调用少于 25 处即报错——否则扫描路径或写法一变，第二段会"全部通过"。
4. 体检第 18 项标签由"文档脚本参数"改为"脚本参数"（两分支同步改，`check-guardrail-integrity.sh`
   的 B 项要求项集合归一；`[全仓项]` 行一起改）。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 现状 | `脚本参数检查通过：文档 107 处 + 脚本/CI 84 处调用，参数全部被对应脚本支持`，退出码 0 |
| 反向 1：`healthcheck.sh` 给 `check-doc-numbers.sh` 多传 `--require-reports2` | 退出码 1：`scripts/healthcheck.sh:231 传了 check-doc-numbers.sh 不认的参数 --require-reports2` |
| 反向 2：`release-check.sh` 把 `check-script-safety.sh --strict` 改成 `--lenient` | 退出码 1：`scripts/release-check.sh:131 传了 check-script-safety.sh 不认的参数 --lenient` |
| 反向 3：`ci.yml` 给 `check-it-not-skipped.sh` 传 `--fail-on-skip` | 退出码 1：`.github/workflows/ci.yml:283 传了 check-it-not-skipped.sh 不认的参数 --fail-on-skip` |
| 反向 3b：`ci.yml` 给 `smoke-start.sh` 传 `--strict` | 退出码 1：`.github/workflows/ci.yml:349 传了 smoke-start.sh 不认的参数 --strict` |
| 反向 4：`it-check.sh` 里加一行 `bash scripts/check-ghost.sh --strict` | 退出码 1：`scripts/it-check.sh:146 调用了不存在的脚本 check-ghost.sh` |
| 反向 5：`MIN_CODE_CALLS` 改成 999 | 退出码 1：`自检失败：脚本/CI 里只解析到 84 处调用（下限 999），解析规则可能失效了` |
| 恢复后 | ✓ 退出码 0；全仓体检 `PASS 22 / FAIL 0` |

**踩坑**

反向 3 第一次喂的参数是 `--strict`，**没变红**——不是漏判，而是 `check-it-not-skipped.sh` 第 30 行
真的写了 `--strict) : ;;`（"默认就是 1，留作显式声明"）。改喂 `--fail-on-skip` 才红。顺带确认了
"正文出现过"这个判据对 python 内嵌参数的脚本（`check-doc-numbers.sh` 用 `'--strict' in args`）同样成立。

**改动文件**

- `scripts/check-doc-script-args.sh`：抽 `check_call()`、新增脚本/CI 扫描段与自检、头注释与汇总口径
- `scripts/healthcheck.sh`：第 18 项标签与 `[全仓项]` 行改名（"文档脚本参数" → "脚本参数"）
- `TESTING.md`：§10 表格第 17 行口径、"命令是假的"那段补 4.6.340 说明

### 4.6.341 单元测试被跳过没人管：红线只写了 IT，surefire 那侧一直空着

**问题**

`@Disabled` 和 `Assumptions.assumeTrue(...)` 的产物是 **skipped**，不是 failure。
surefire 汇总行长这样：`Tests run: N, Failures: 0, Errors: 0, Skipped: M`——M 不影响退出码。
于是一条测试被禁用之后：断言一次都没跑、**测试条数照算**（README 的"单元测试 N 条"仍然对得上，
`check-doc-numbers.sh` 也判"一致"）、覆盖率可能因为少了分支反而好看、四个 job 全绿。

`AGENTS.md` 第 4 节红线第 3 条只写了"**IT** 静默跳过由 `check-it-not-skipped.sh` 判失败"，
surefire 这一侧从来没有对应物。仓库里已存在 2 处 `assumeTrue`（`asura-skywalking` 的
`TraceIdsTest`、`asura-test` 的 `ContainerBaseStartupIT`），一直靠人记得它们是合理的。

**修法**

1. 新增 `scripts/check-skipped-tests.sh`（体检**第 23 项**），判三个维度：
   - A 静态：`src/test/java` 下出现 `@Disabled` / `@EnabledIf` / `@DisabledIf` / `@DisabledOnOs` /
     `@DisabledOnJre` / `@DisabledForTest` / `assumeTrue` / `assumeFalse`，必须在
     `scripts/skipped-tests.txt` 登记（路径 TAB 符号 TAB 理由），且符号要对该文件登记的那个；
   - B 报告：现存 surefire 报告里 `skipped>0` 的类同样必须登记；**没有报告时明确打印"未核对"**，
     不把"没核对"说成"没跳过"（干净检出的 `structure` job 就是这种情况）；
   - C 过期：登记表的路径必须还在、文件里还得看得到那个符号，删测试要顺手删登记。
   自检三条：登记表一条有效行都没有 → 报错；全仓扫到的测试源文件 <50 → 报错；
   全仓模式下一处跳过写法都没命中而表里有登记 → 报错。
2. 新增 `scripts/skipped-tests.txt`，登记现存 2 处并写清"另一种环境另有覆盖"。
3. 接入体检全仓与单模块两分支（单模块标 `[全仓项]`：登记表是全仓口径，传模块名会把别人的登记判成过期）。
4. `ci.yml` 的 `full` job 在"集成测试不许静默跳过"之后加一步"单元测试不许被跳过"——那里刚跑完
   verify，surefire 报告就在各模块 target 下。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 现状 | `2 处跳过写法全部登记在案；测试源文件 1038 个、surefire 报告目录 71 个`，退出码 0 |
| 反向 1：给 `JJwtHsTest` 加 `@org.junit.jupiter.api.Disabled(...)` 不登记 | 退出码 1，点名 `JJwtHsTest.java:40 用了 @Disabled … 没有这个文件的登记` |
| 反向 2：在已登记的 `TraceIdsTest` 里加 `assumeFalse(false)` | 退出码 1：`用了 assumeFalse，而登记表里这个文件登记的是：assumeTrue` |
| 反向 3：登记表加一条不存在的路径 | 退出码 1：`登记的 asura-ghost/… 已经不存在` |
| 反向 4：造 `tmp-fake-mod/.../TEST-org.asura.GhostTest.xml`（skipped=1） | 退出码 1：`有 1 条跳过，但没有 GhostTest 的登记` |
| 反向 4b：同上但目录名以 `.` 开头 | 同样退出码 1（口径一致性反证） |
| 反向 5：登记表清空只剩注释 | 退出码 2：`一条有效登记都没有` |
| 单模块模式 `check-skipped-tests.sh --strict asura-jwt` | 退出码 0（0 处跳过、13 个源文件、1 个报告目录，自检下限自动降到 1） |
| 全仓体检 | `PASS 23 / FAIL 0`（共 23 项，75 秒） |

**踩坑（四处，都是反向验证逼出来的）**

1. 首版正则只认裸 `@Disabled`，`@org.junit.jupiter.api.Disabled(...)` 这种带包名的写法直接漏过去——
   反向 1 第一次没变红才发现。正则改成允许包名前缀，符号识别也改成按子串优先级判（`@DisabledOnOs`
   不能被当成 `@Disabled`），过期检查改成"词边界匹配"，FQN 写法才算数。
2. 报告维度原来用 `glob(**/target/surefire-reports/TEST-*.xml)`，而 `**` **不进以 `.` 开头的目录**，
   同一脚本里 `find` 却会进——两个维度口径不一致，隐藏目录里的报告能整段漏掉。改成 `os.walk`。
3. 新项插在"发版闸门"后面时带了一行注释，`check-release-gate.sh` 按"连续的 `run_check` 行"分组，
   注释把组切成两段 → 体检项数数成 22（真值 23），第 22 项反过来先报红。改成分组时跳过注释行不打断。
4. 单模块模式的源文件下限原来固定 50，`asura-jwt` 只有 13 个测试类会直接自检失败；
   改成"传了模块名就降到 1"，同时把"一处都没命中"那条自检限定为全仓模式。

**改动文件**

- `scripts/check-skipped-tests.sh`：新增，三维度判定 + 三条自检
- `scripts/skipped-tests.txt`：新增，2 条登记（skywalking 的无 agent 断言、`asura-test` 的 Docker 基类）
- `scripts/healthcheck.sh`：全仓分支加第 23 项"跳过测试"，单模块分支加 `跳过测试[全仓项]`
- `.github/workflows/ci.yml`：`full` job 加"单元测试不许被跳过"一步（含 step summary）
- `scripts/check-release-gate.sh`：分组时注释行不打断（第 3 处踩坑）
- `scripts/release-check.sh`：头注释 22 项 → 23 项（两处，`check-release-gate.sh` 的 C 项会立刻抓）
- `TESTING.md`：§10 标题/表格（22 → 23 项，新增第 23 行）、§6 三档表、§7 怎么跑两处、
  单模块验收标准、§11 发版闸门表；`AGENTS.md` §3 两处；`HEALTHCHECK.md` 重生成两遍

### 4.6.342 清理脚本的 filter 是"不删别人容器"的唯一防线，而它没人看

**问题**

`scripts/clean-testcontainers.sh` 里两行是这台机器上**唯一会真删东西**的地方：
`docker rm -fv $CONTAINERS` 与 `docker volume rm $ORPHANS`。它们不越界，靠的是两个 filter：
容器取 `docker ps -aq --filter "label=org.testcontainers=true"`，卷取 `dangling=true` + `^[0-9a-f]{64}$`。

问题在于这条边界**只写在头注释和 AGENTS 红线第 6 条里，没有任何机器检查**。三种改法都能让边界失效，
而改的人当时完全看不出问题——脚本照样跑完、退出码 0、"已清 N 个容器"照样打印：

1. 把 `--filter "label=org.testcontainers=true"` 删掉或抄漏 `=true` → 变成删**全部**容器；
2. 图直观改成 `--filter "name=asura-"` → 名字前缀会匹配到 `asura-mysql`（用户自己的库）；
3. 图省事换成 `docker system prune -f` → 连卷、网络、镜像一起清，且不看 label。

卷那一侧同理：把 `grep -E '^[0-9a-f]{64}$'` 放宽成 `.*`，具名数据卷会被当成匿名卷删掉。
这类事故**不可逆**，而且与"测试是否通过"毫无关系——四条 job 全绿，事后才发现某个库没了。

**修法**

1. 新增 `scripts/check-container-cleanup-scope.sh`（体检**第 24 项**），扫 `scripts/*.sh` 与
   `.github/workflows/*.yml`（跳过注释行、`echo`/`say`/`printf` 提示行、以引号开头的字符串续行、脚本自身），判四条：
   - A `docker rm` / `rmi` 的参数必须是变量，且该变量由 `docker ps … --filter "label=org.testcontainers=true"` 赋值；
     写成 `$(docker ps -aq)`、字面容器名、或变量来源不含该 filter → 报错；
   - B `docker volume rm` 的参数必须由 `dangling=true` 且 `^[0-9a-f]{64}$` 过滤的变量来；
   - C `docker system|container|volume|network prune` 一律报错（不看 label，会波及用户容器与卷）；
   - D 任何 `--filter name=` 报错（名字前缀会匹配用户容器）。
   `image prune` / `builder prune` 允许，但必须登记在 `scripts/container-cleanup-allow.txt`。
   自检：解析到的删除类命令少于 2 条 → 报错（脚本结构一变就"全部通过"）。
2. 新增 `scripts/container-cleanup-allow.txt`：登记 `ci.yml` 的 `sudo docker image prune -af`
   （CI runner 是临时机器，只清悬空镜像，不碰容器与卷）。
3. 接入体检全仓与单模块两分支（单模块标 `[全仓项]`：白名单是全仓脚本清单）。
4. 顺带补 `AGENTS.md` 红线第 3 条：单测侧的 `skipped` 由 4.6.341 的 `check-skipped-tests.sh` 管，
   有理由的跳过要登记在 `scripts/skipped-tests.txt`——原来这句只提 IT。

**实测数字**

| 项 | 结果 |
| --- | --- |
| 现状 | 解析到 3 条删除类命令（`clean-testcontainers.sh` 的 `rm -fv` / `volume rm`、`ci.yml` 的 `image prune -af`），全部合规，退出码 0 |
| 反向 1：`docker rm -fv $(docker ps -aq)` | 退出码 1：`docker rm -fv $(docker ps -aq) … 直接删字面量/命令替换，没有经过 label 过滤的变量` |
| 反向 2：`--filter "label=org.testcontainers=true"` 改成 `--filter "name=asura-"` | 退出码 1：`docker rm 的参数（$CONTAINERS）不是由 --filter "label=org.testcontainers=true" 得到的` |
| 反向 3：卷过滤放宽成 `grep -E '.*'` | 退出码 1：`docker volume rm 的参数（$ORPHANS）不是 dangling + 64 位十六进制过滤过的匿名卷` |
| 反向 4：`it-check.sh` 追加一行真执行的 `docker system prune -f` | 退出码 1：`it-check.sh:146 出现 docker system prune——它不看 label，会波及用户容器/卷，一律不许` |
| 反向 5：自检下限 2 → 99 | 退出码 2：`只解析到 3 条删除类 docker 命令（下限 99），解析规则可能失效了` |
| 全仓体检 | `PASS 24 / FAIL 0`（共 24 项，60 秒） |

**踩坑（两处）**

1. 首版把**自己正文里的反例说明**当成违规：脚本里写着"`docker volume rm` 直接删字面量…"这句文案，
   以及 `healthcheck-report.sh` 里跨行的引号续行（`'（docker rm -f 不带 -v 会漏下卷…'`），
   首跑直接报 4 条假问题。修法：跳过自身文件、跳过以引号开头的续行（它们和 `echo` 一样只是文案）。
2. `problems=$(grep -vc … || echo 0)` 在"无匹配"时输出两行（`grep -vc` 打 `0` 且退出码 1，`||` 又打一个 `0`），
   于是 `[ "0\n0" -gt 0 ]` 报 `integer expression expected`。改成 `problems=${problems:-0}`，不靠 `|| echo`。

**改动文件**

- `scripts/check-container-cleanup-scope.sh`：新增，四条判定 + 一条自检
- `scripts/container-cleanup-allow.txt`：新增，登记 `ci.yml` 的 `image prune -af`
- `scripts/healthcheck.sh`：全仓分支第 24 项"清理范围"，单模块分支 `清理范围[全仓项]`
- `AGENTS.md`：§3 两处 24 项口径；红线第 3 条补单测侧闸门
- `scripts/release-check.sh`：头注释 24 项（两处）
- `TESTING.md`：§10 标题/表格（新增第 24 行）、§6 三档表、§7 怎么跑两处、单模块验收标准、§11 表格
- `HEALTHCHECK.md`：重生成两遍

### 4.6.343 等价变异登记了却不参与判定：守门随机红，人被训练成忽略红灯

**问题**

main 上 `3a6dbf9d` 的 CI（run `53256214426`）里 `变异测试（断言强度）2/3` 失败：`asura-ai-alibaba`
得分 **96.1%（348/362，存活 14）**，低于基线 96.4%，判定 FAIL。而 `--show 5` 打出来的 5 条存活
全是 `Calculator::skipSpaces` 那几处——它们**早就逐条登记在 `scripts/mutation-equivalents.txt`
第 90-94 行**，理由写明「`parseTerm()` 返回时已把空白吃完，这处再跳是空操作」。

问题就是：登记表在脚本里**只被 `grep -c` 数了个条数当提示**（348-354 行），判定照旧拿裸分数
比阈值和基线。三个后果：

1. 杀不掉的等价存活永久压着分数，基线是按某次"运气好"（少 1 个存活）冻结的 96.4%，
   于是同一个提交**本地 349/362 过、CI 348/362 挂**，红灯与代码改动无关；
2. 打印里写着"已登记为等价变异"，判定却还是 FAIL——看的人只会学到两件事：忽略这个红灯，
   或者去调基线。守门当场失效；
3. 登记表、`MODULE_REVIEW` 里那些"1 个等价变异已登记"的记录，都只是注释，没有任何机器力量。

**修法**

1. `scripts/mutation-check.sh` 让登记真正进入判定：
   - PIT 的 XML 解析多输出一份**不截断**的存活位置清单（`__SURV__类.方法:行号`），
     和 `--show` 控制的人读明细分开；
   - 逐条与 `mutation-equivalents.txt` 按「模块 + 位置」两列等值比对（`awk -F'\t'`），
     命中的按**已杀死**计入分子（`EQ_HIT`），分母不变——所以换口径只会让分数持平或升高，
     历史基线仍然可比；
   - 阈值、棘轮、`--write-baseline` 一律改用 `JUDGE_SCORE`，并打印
     「其中 N 条存活已登记为等价变异，按已杀死计入：达标口径 X%」与
     「存活 N 条：这几条是登记过的等价变异，另外 M 条才是真要补断言的行」；
   - 某模块登记了 N 条、本次只匹配 M 条时提示"其余这次没被判存活"（可能已补测试杀掉，或代码挪了行号）。
2. 新增 `scripts/check-mutation-equivalents.sh`（体检**第 25 项**），把登记表本身也管住：
   判定链还在（`EQUIVALENTS=` + `grep -w EQ_HIT` / `JUDGE_SCORE`，防止退回"只打印条数"）、
   格式为「模块<TAB>类.方法:行号<TAB>理由」、理由 ≥ 20 字（`TODO` 式登记等于没登记）、
   模块在 `MUTATION_MODULES` 白名单里、类文件在该模块 `src/main/java` 下存在、方法名在文件里、
   行号不超过文件行数（代码缩了行号过期就报，逼着登记跟着代码走）。自检下限 50 条。
3. 接入 `healthcheck.sh` 两分支（单模块标 `[全仓项]`）；`TESTING.md` §9 第 4 条补"登记必须参与判定"
   的口径与本次事故、§10 表格新增第 25 行、项数口径 24 → 25（7 处）；`AGENTS.md` 2 处；
   `scripts/release-check.sh` 头注释 2 处。

**实测**

- `bash scripts/mutation-check.sh asura-ai-alibaba --show 3`：`96.4%（349/362，存活 13）`，
  13 条全命中登记 → **达标口径 100.0% PASS**（改前：同样输入照样可能被基线判 FAIL）。
- 反向 1（按位置而非按模块计数）：把登记表里 `Calculator.evaluate:44` 改成 `Calculator.evaluate:999`，
  同一份代码 → `99.7%`，打印「登记了 13 条、本次只匹配到 12 条」与「另外 1 条才是真要补断言的行」。
- 反向 2（新守卫能真红，5 条全中）：`EQ_HIT` 改名成 `EQ_HITS_OLD` → 判定链红；理由改成 `TODO` → 理由红；
  模块改成 `asura-ghost-module` → 白名单红；`Calculator` 改成 `GhostClass` → 源码红；登记表清空 → 自检 exit 2。
- 全仓体检 `PASS 25 / FAIL 0`（53s）；`check-doc-numbers.sh --strict` 数字一致（12 处项数口径全对上）。

**改动文件**

`scripts/mutation-check.sh`、`scripts/check-mutation-equivalents.sh`（新）、`scripts/healthcheck.sh`、
`scripts/release-check.sh`、`TESTING.md`、`AGENTS.md`、`HEALTHCHECK.md`（生成物）、`MODULE_REVIEW.md`。

## 5. 全局待确认

1. 空壳模块如何处理——已定：逐模块确认"删除/补示例"，见 4.5
2. 主代码里的 `System.out.println`——已定，**已收口，见 4.9**。
   当前实测口径：全仓主代码 `grep System\.out` 剩 **7 处 / 7 个文件 / 6 个模块**，
   全部是注释或 Javadoc 里的字样（`asura-basic`、`asura-code-executor`、`asura-example`、
   `asura-hazelcast` 2 处、`asura-resilience`、`asura-temporal` 各 1 处，内容都是"整改前这里是 `System.out`"
   这类叙述），**真实调用 0 处**。原条目记的"28 处 / 11 文件 / 6 模块"是 4.7 批以前的数字，已过期。
   判定原则不变：①**诊断/追踪类**一律改 slf4j 并给级别，因为 `System.out` 在容器里不走日志框架、
   没有时间戳、没法按级别过滤、也和 traceId 关联不上；②**本身就是程序输出**的保留 `System.out`：
   `main` 演示方法、CLI 工具的终端输出、以及 `asura-code-executor` 这类"捕获用户代码 stdout"的场景——
   改成 slf4j 反而是错的，它要的就是原始标准输出。后续模块走到第 3 节流程时仍按此逐处判定，不做批量替换。
3. 硬编码口令改为「环境变量 + 本地默认值」——已定：**可接受，作为标准写法**。
   前提是三条同时满足：①默认值必须是本地能直接跑的（`localhost`、项目占用的端口），不能是别人的内网 IP；
   ②README 里点名哪些值是演示用的；③凭据类（密码、token、secret）不给默认值，缺失即启动失败。
   反例就是 `asura-redis-reactive` 原来的 `spring.redis.host=192.168.31.149`——默认值指向一台别人机器，
   本地跑不起来还会把数据写过去。已按此规范改为 `REDIS_HOST`/`REDIS_PORT` + `localhost:6380`。
4. 批次顺序是否按 4.1 → 4.5 执行——已按此执行完毕，4.5 已完结，新增 4.6 承接遗留缺陷
5. Excel 能力归属——已定：统一 `asura-fastexcel`（4.5 删除 `asura-poi`），POI 仅作为其传递依赖存在
6. `asura-knife4j` 与 knife4j/springdoc 版本冲突——已定，见 **4.8**。
   `asura-restful` 早已换官方 springdoc，不受影响。`asura-knife4j` 实测确实踩同一个坑，但**只在
   `knife4j.enable=true` 时触发**（默认 false 时增强早返回，`/v3/api-docs` 与 `/doc.html` 都正常）。
   原条目里"升级 knife4j 到 4.6.0+"这个选项**不存在**：Maven Central 上该 artifact 最新就是 4.5.0。
   最终裁决：保留 UI、关掉服务端增强，把边界写进 README 并用测试钉住。
7. SkyWalking agent 对 Spring Framework 6/7 的适配——**上游限制，只能等**。
   agent 9.8.0 的 Spring MVC 插件最高 `5.x`，Boot 4 上实测 `NOT_INSTRUMENTED`
   （见 `#### asura-skywalking`）。升级 agent 后应重新验证 `/api/trace` 是否变成 `TRACED`。
8. 版本号是否落 `1.0.0` 并打 tag——**已定，已执行，见 4.15**。
   落版前提是"模块一致性与文档一致性都无欠账"，4.13 / 4.14 之后这两个条件已满足。
   已打 `v1.0.0`；后续开发从 `1.1.0-SNAPSHOT` 起，不在 tag 之上直接提交。
