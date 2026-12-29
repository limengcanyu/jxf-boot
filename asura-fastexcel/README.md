# asura-fastexcel

Excel 导入导出：上传一个 xlsx，按"固定列 + 动态列"解析成结构化 JSON；或者反过来，把数据写成两个 sheet 的 xlsx。

## 1. 这个模块解决什么问题

业务里的表经常是"前面几列固定，后面每列代表一个场景"：BOM 的 9 个零件固定列之后，每个"样车编号"占一列；通用的项目表之后，每个"项目A-阶段1"这样的组合占一列。列数是数据决定的，写不出 POJO。

这个模块用两条约定把这种表变成对象：

- **固定列**：实现 `ExcelFixedColumnAble`，用 `fieldNameToIndexName` 声明"我的哪个字段对应 Excel 的哪一列"；
- **动态列**：实现 `ExcelDynamicColumnAble`，用 `headToIndexName` 声明"表头名落在我的哪个字段、这一格的值落在我的哪个字段"。

解析时每行产出 `ExcelDataVO<T, D>`：一个固定列对象 + 一列一条的动态列对象。导出时反过来，动态列名从数据里汇总去重后生成表头。

> 整改前这个模块有 6 个问题会直接让人用不下去，见第 5 节。最典型的一条：
> `POST /api/excel/uploadFullConfigBom` **无论传什么文件都返回 400**，因为 controller 里留了一段
> "模拟动态列校验错误"的调试代码，把每行的零件号置成 `null` 再交给校验器。

## 2. 运行

```bash
mvn -pl asura-fastexcel -am -DskipTests=true clean package
java -jar asura-fastexcel/target/asura-fastexcel-1.6.10-SNAPSHOT.jar
# 端口 8173
```

改 `src/main/resources` 后要 `clean package`，否则 jar 里还是旧的 `application.yml`。

## 3. 接口

| 接口 | 作用 |
| --- | --- |
| `POST /api/excel/uploadAndParseExcel` | 通用模板：固定列 项目 / 阶段 / 标识 / 备注 |
| `POST /api/excel/uploadFullConfigBom` | 全配置 BOM：9 个固定列 + 按"样车编号"展开的动态列 |
| `GET /export/export-excel` | 导出 `sheet1`（动态列）+ `sheet2`（固定列） |

```bash
curl -s -F "file=@/tmp/upload_ok.xlsx" http://localhost:8173/api/excel/uploadAndParseExcel
```

```json
{"fileName":"upload_ok.xlsx","rowCount":2,"rows":[
  {"rowNum":2,"fixedColumn":{"project":"项目A","stage":"阶段1","identifier":"ID-1","remark":"备注1"},
   "dynamicColumns":[{"head":"项目A-阶段1","columnValue":"10"},{"head":"项目A-阶段2","columnValue":"20"}]},
  {"rowNum":3,"fixedColumn":{...},"dynamicColumns":[{...}]}
]}
```

失败都走统一响应体 `{"code":<status>,"msg":"..."}`，**框架自己抛的 4xx 也一样**：

| 场景 | HTTP | msg |
| --- | --- | --- |
| 空文件 / 无文件名 | 400 | 上传的文件不能为空 / 上传的文件没有文件名 |
| 非 Excel | 400 | 仅支持 Excel 文件（.xls / .xlsx），收到的是：dummy.txt |
| 缺固定列 | 400 | Excel 缺少必填固定列：阶段 |
| 行校验失败 | 400 | Excel 数据校验失败：\nExcel 第3行：阶段为必填项，未填写 |
| 行数超限 | 400 | 数据行超过上限 50000 行，请拆分后分批导入 |
| 文件损坏/截断/加密 | 400 | 无法解析 Excel 文件：文件可能已损坏、被截断或加了密码保护 |
| 整张表没有表头 | 400 | Excel 第一个 sheet 的第 1 行没有表头：文件可能是空的，或者不是有效的 xlsx/xls |
| 数字列写了非数字 | 400 | Excel 第2行 [序号] 列：字段 serialNumber 的值 [abc] 不是合法的数字 |
| 表头为空但列里有数据 | 400 | Excel 第2行 第5列：表头为空但这一格有数据 [xx]，请补上表头或删掉该列 |
| 数据在了表头范围之外的列 | 400 | Excel 第2行 第6列：表头里没有这一列（表头共 5 列），这一格的数据 [9] 不会被导入，请补上表头或删掉该列 |
| 文件超过 32MB | 413 | 上传文件超过大小限制 |
| 拿 JSON/文本打导入接口 | 415 | 该接口只接受 multipart/form-data（含 file 字段），收到的是：application/json |
| 连 `Content-Type` 都没带 | 415 | 该接口只接受 multipart/form-data（含 file 字段），请求没有指定 Content-Type |
| 声明了 multipart 但 body 对不上 boundary | 400 | 缺少必要参数：file（Tomcat 解析出 0 个 part） |
| multipart 里没有 `file` 字段 | 400 | 缺少必要参数：file |
| 方法写错（如 `GET` 打导入） | 405 | 请求方法不支持，该接口支持：[POST] |
| 路径写错 | 404 | 接口不存在：/api/excel/nope |
| 上传能成功但 `Accept` 只收 XML | 406 | Accept 无法满足：该路径只产出 [application/json] |

**同一套信封，不管 `Accept` 写了什么。** 上面每一行的 `Content-Type` 都是 `application/json`，
body 都是 `{"code":…,"msg":…}` 两个字段。返回 `Map` 时错误响应自己还要走一遍内容协商，
实测 `Accept: application/xml` 打 405 拿到的是**空 body**、`Accept: text/html` 打未知路径拿到的是
Boot 的 Whitelabel HTML 页——错误信封发不出去比没有信封更糟。所以处理器统一返回
`ResponseEntity<byte[]>` + 显式 `application/json`：字节数组不再参与协商。

```bash
curl -D - -o /tmp/export.xlsx http://localhost:8173/export/export-excel
# Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet
# Content-Disposition: attachment;filename="export.xlsx";filename*=UTF-8''%E5%8A%A8%E6%80%81%E5%AF%BC%E5%87%BA.xlsx
```

## 4. 类与约定

```
org.asura.fastexcel
├── AsuraFastexcelApplication          启动类，@ConfigurationPropertiesScan
├── config/FastExcelProperties         maxRows / maxErrorRows
├── controller/ExcelUploadController   两个导入接口 + 上传前文件检查
├── controller/ExportController        双 sheet 导出，响应头在这里定
├── dto/ImportResult                   record，(fileName, rowCount, rows)，内嵌 Row<T,D>(rowNum, fixedColumn, dynamicColumns)
├── exception/GlobalExceptionHandler   400 / 404 / 405 / 406 / 413 / 415 / 500（一律 JSON）
├── exception/ExcelImportException     "用户能自己改"的导入错误（继承 IllegalArgumentException）
├── service/ExcelImportService         读流 → listener → 结果，统一 sheet 0 + 表头 1 行
├── util/ExcelDataGenericAnalysisEventListener   SAX 逐行回调，产出 ExcelDataVO
├── util/FastFieldSetter               按字段名反射赋值（含文本 → 数字的转换）
├── validator/GenericExcelDataValidator  JSR-380 行校验，错误按行号汇总
├── sample/DynamicColumnSampleData     动态列导出的演示数据
├── sample/FixedColumnSampleData       固定列导出的演示数据
└── vo/                                两个 *Able 接口、四个 VO、ExcelDataVO
```

已删除（精确 grep 确认零引用，共 570+ 行）：`util/ReflectionFieldSetter`、`util/ReflectCacheUtil`、`util/ExcelDataAnalysisEventListener`、`util/FieldNameMapGenerator`、`util/SchemaFieldMapGenerator`、`util/DynamicExcelReaderUtil`、`vo/OrderExcelDataVO`。最后一个是继承 `ExcelDataVO` 又重复声明同名字段遮蔽父类的半成品。

`vo/` 下的 VO **必须保留 `@Data` 可变 POJO**：`BeanUtils.instantiateClass` 造实例后由 `FastFieldSetter` 反射赋值，record 没有无参构造也没有 setter。这是反射驱动解析的代价，不要顺手改成 record。

## 5. 关键实现说明

**行号要 +1**

`context.readRowHolder().getRowIndex()` 是 0-based，而表头占第 0 行。原来直接把它当行号返回，数据在 Excel 第 2 行却提示"第1行"——用户按提示去第 1 行看到的是表头。现在 `getRowIndex() + 1`，提示里的行号和 Excel 左侧的行号一致。

**为什么"全配置 BOM"一直是 400**

controller 里有这么一段：

```java
excelDataList.forEach(row -> row.getFixedColumn().setPartNumber(null));  // 模拟动态列校验错误
validator.validateAndThrow(excelDataList);
```

`OrderExcelDynamicColumnVO.partNumber` 带 `@NotBlank`，所以每行必然报"动态列[样车编号1]：[零件号]必填项未填写"。这段调试代码删掉后接口才通。

**动态列的零件号来自固定列**

BOM 模板里"样车编号"那几列只有 `Y/N` 这样的标记，零件号在固定列。所以解析完一行后要把固定列的 `partNumber` 回填进每条动态列明细，否则动态列对象自己的 `partNumber` 是空的、校验必挂。

**不要往日志里打整份解析结果**

原来 `doAfterAllAnalysed` 里有一句 `log.info(JSONUtil.toJsonPrettyStr(resultList))`：一次上传几万行，日志文件瞬间几百 MB，而且把业务数据（零件号、车型）全写进日志。现在只打行数，`debug` 级别。

**校验器要认 Spring 的 MessageInterpolator**

原来 `Validation.buildDefaultValidatorFactory()` 手工建工厂，并且挂了个 `Runtime.getRuntime().addShutdownHook` 去关——不认 Spring 配置的 `MessageInterpolator` 和 Locale，国际化文案永远出不来。现在注入容器里的 `jakarta.validation.Validator`。

错误行号用 `LinkedHashMap` 收集：原来的 `HashMap` 让"第2行、第10行"的提示顺序不稳定，同一份文件两次上传顺序可能不同。

**响应里不该出现映射元数据**

`ExcelFixedColumnAble` / `ExcelDynamicColumnAble` 上的 `getFieldNameToIndexName()` 这类方法，Jackson 会把它们当 bean 属性序列化，于是每条记录的 JSON 里多出 `fieldNameToIndexName`、`headToIndexName`、`indexNameToHead`、`indexNameToIndexValue` 四坨重复数据。四个映射方法现在都标了 `@JsonIgnore`。

**导出的中文文件名要给两个头**

只写 `filename=` 时，中文需要百分号编码，Chrome 认 `filename*`，老浏览器只认 `filename=`。两个都给：`attachment;filename="export.xlsx";filename*=UTF-8''%E5%8A%A8...`。

`HttpUtils.encodeUtf8` 用的是 `%20` 而不是 `+`：`URLEncoder` 把空格编成 `+`，那是 `application/x-www-form-urlencoded` 的规则，放进 `Content-Disposition` 文件名里浏览器会显示成一个加号。

**只有自己的异常类型才回显消息**

`GlobalExceptionHandler` 把 `IllegalArgumentException` 一律当 400 并原样回显消息。问题是 POI 的
`UnsupportedFileFormatException`、`EmptyFileException` 也继承 `IllegalArgumentException`，
一个截断的 xlsx 会把 `No valid entries or contents found, this is not a valid OOXML (Office Open XML) file`
直接端给用户。所以模块内所有"给用户看"的错误统一抛 `ExcelImportException`（`IllegalArgumentException`
的子类），处理器只回显它，其余一律回固定文案 `无法解析 Excel 文件…`，原始异常只进日志。

**损坏的文件原来报 500**

截断/损坏/加密的 xlsx 会让 FastExcel 抛 `ExcelAnalysisException`（包着 POI 的 `InvalidFormatException`），
整改前落进兜底分支变成 500「服务器内部错误，请查看服务端日志」——责任在调用方的文件，提示却说服务端坏了。
现在单独 `@ExceptionHandler(ExcelAnalysisException.class)` → 400。

**数字列要宽容，但拒绝时要说清是哪一格**

Excel 里的数字格被人存成文本时常带小数点或千分位（`1.0`、`1,000`）。原来直接 `Long.parseLong`，
抛的是 `NumberFormatException`——它继承 `IllegalArgumentException`，于是被当成"给用户看的消息"原样回显，
用户看到的是 `For input string: "1.0"`：既没说哪一格，也把 JDK 的内部措辞端了出去，而 `1.0` 本身是合法输入。
现在统一按 `BigDecimal` 解析：
整数值（含 `1.0`、`1,000`、`1，000`）收下，真带小数（`1.5`）明确拒绝并指出"第几行、哪一列、哪个字段"，
异常类型是 `ExcelImportException` → 400。

**表头为空的列不再变成 `动态列[]`**

表头为空的列原来也进动态列，明细的列名是空串，校验报 `动态列[]：动态列名称为必填项`——用户根本不知道该改哪列。
现在空表头列不进动态列，只在"该列有数据"时报 `第 N 行 第 M 列：表头为空但这一格有数据`；
整张表连表头都没有时（典型是 txt 改名成 .xlsx）报"第 1 行没有表头"，而不是"缺少全部固定列"。

**表头范围之外的列不再静默丢弃**

表头 5 列、数据行第 6 列有值（表格右侧被追加了一列，表头没跟着补）时，这一格既不是固定列
也不是动态列，**取数时根本不会读到**：原来整份文件"导入成功"，只是那一格的数据凭空消失，
用户没有任何线索。现在按"表头为空但有数据"同一口径直接报 400 并指出第几行第几列，
格子是空的则不打扰（`rowOf` 里常有的尾随空列不算错）。

**`FastFieldSetter` 要自己做类型转换**

Excel 取出来的每一格都是字符串，而 `OrderExcelFixedColumnVO` 里 `serialNumber` 是 `Long`、`level`/`usageQuantity` 是 `Integer`。直接 `field.set(target, "1")` 抛 `Can not set java.lang.Integer field ... to java.lang.String`。`batchSetFieldValues` 原来没有这层转换（单个赋值有），单元测试一跑就炸——现在两条路径共用同一个 `coerce()`。

## 6. 配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `server.port` | `8173` | Web 端口，可用 `SERVER_PORT` 覆盖 |
| `spring.servlet.multipart.max-file-size` | `32MB` | 单个上传文件上限 |
| `spring.servlet.multipart.max-request-size` | `32MB` | 整个请求上限 |
| `asura.fastexcel.max-rows` | `50000` | 单次导入的数据行上限，超过直接拒 |
| `asura.fastexcel.max-error-rows` | `20` | 校验失败时最多回显多少行 |

`max-rows` 不是"限流"而是"保护内存"：虽然是 SAX 逐行读，但结果列表要整体返回给调用方，几十万行会直接把堆撑爆。真要导大表，该走"落库 + 异步任务"。
## 7. 测试

```bash
mvn -B -pl asura-fastexcel -am -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false test  # 104 条单元
mvn -B -pl asura-fastexcel -am -Dtest='*IT' -Dsurefire.failIfNoSpecifiedTests=false test   # + 18 条集成
```

104 条单元 + 18 条集成，行 **519/519**、分支 **170/170**、方法 **105/105**，四口径全 100%
（jacoco 只看 `src/main`）。两条原本"正常走不到"的分支现在都有接缝钉住：
`FastFieldSetter#readField`（`catch (IllegalAccessException)`，`setAccessible(true)` 之后 `field.get`
不可能抛）与 `ExcelDataGenericAnalysisEventListener#isOutsideHead` 的 `columnIndex == null` 侧
（列号为 null 的格子不参与越界判定，否则拼报错文案时 `columnIndex + 1` 会 NPE，提示变 500）。
本模块不依赖任何容器。

| 测试类 | 条数 | 覆盖什么 |
| --- | --- | --- |
| `ExcelDataGenericAnalysisEventListenerTest` | 15 | 表头分固定列/动态列、缺固定列整份拒掉、**整张表没有表头时的专门提示、空表头列有数据时报"第几行第几列"、`1.0` 认作 1 与 `abc` 的定位提示**、固定列按名取、空单元格不生成明细、**表头范围之外的列有数据时报"第几行第几列"而不是静默丢掉**、行号按 Excel 计、超行上限、空行跳过、BOM 模板展开 |
| `FastFieldSetterTest` | 30 | String/Long/Integer/Double/Boolean/BigDecimal 转换、**`1.0`/`1,000` 的文本数字、`1.5` 填整数列明确拒绝、非数字抛 IllegalArgumentException 而不是 NumberFormatException**、基本类型 int/long/double/boolean、空文本置 null、基本类型收 null 保留默认值、父类字段、批量赋值、未知字段报错、record final 字段拒绝、缓存清理**（清 ChildVo 必须连父类条目一起清、别的类的条目一个都不许动）** |
| `ExcelUploadControllerTest` | 8 | 两个模板的结果映射、空文件/无文件名/非 Excel 前置拒绝、后缀大小写、**老的 `.xls` 后缀放行**、IOException 透传 |
| `ExcelImportServiceTest` | 4 | 两个模板读真 xlsx（现场造字节流）、行号、空单元格、缺固定列、取流失败 |
| `ExcelColumnVoContractTest` | 6 | 四张映射表互逆、字段名都落在索引键集里、getter/setter 往返 |
| `ExportControllerTest` | 4 | xlsx 正式 MIME、`filename` + `filename*` 双写、两个 sheet 读回、取流/写入失败的分支 |
| `GlobalExceptionHandlerTest` | 20 | 每条错误的**状态码 + `Content-Type` + body 三样一起断**、`ExcelAnalysisException` → 400、被包一层的自家异常原样透出、POI 的英文内部消息一律替换成固定文案、兜底不回显内部消息、非 multipart → 415（无 `Content-Type` 另一种文案）、真 multipart 但解析失败 → 400、`consumes` 不匹配 → 415、`Accept` 不满足 → 406（含"支持列表为空"的兜底）、404 补前导斜杠、`"`/`\\`/换行/控制字符的 JSON 转义 |
| `GenericExcelDataValidatorTest` | 8 | 干净数据放过、单/多字段缺失、动态列必填、错误行数上限、**错误数恰好等于上限时不谎报"还有后续问题"**、行号顺序、无错不抛 |
| `FastExcelPropertiesTest` | 3 | 显式值保留、非正数兜底默认 |
| `SampleDataTest` | 2 | 导出演示的 2+2 行与 biw001~biw004 动态列 |
| `ImportResultTest` | 1 | `fileName / rowCount / rows` 三层契约 |
| `AsuraFastexcelApplicationTest` | 1 | `main` 交给 `SpringApplication.run`（mock 静态方法，不起端口） |
| `ExcelImportIT` | 15 | 正常导入、行号是 Excel 行号、缺固定列、空值校验、BOM 导入、非 Excel、行数超限、损坏 xlsx → 400、`1.0`/`abc` 的宽容与定位，**以及六条框架错误：JSON 打导入 → 415、无 `Content-Type` → 415、坏 boundary → 400、未知路径 + `Accept: text/html` 仍是 JSON 404、方法错 + `Accept: application/xml` 仍有 body、合法上传 + `Accept: application/xml` → 406** |
| `ExportIT` | 3 | Content-Type、中文文件名双头、双 sheet 读回并对表头与数据 |

为什么停在 99.0%：只有 `FastFieldSetter` 的 5 行没覆盖到——隐式默认构造器（全静态方法、从不实例化，JaCoCo 记在类声明行上）；
`getFieldValue` / `batchSetFieldValues` 里兜 `IllegalAccessException` 的两处 catch——`initClassFields` 已经
`setAccessible(true)`，`Field.get` 不会抛它（权限不够时抛的是 `InaccessibleObjectException`，属于 RuntimeException）；
`initClassFields` / `getField` 里 `clazz == null`、`superClass == null` 的短路侧（正常类都有父类）；
以及监听器里 `indexNameToColumnIndex.get(indexName) == null` 的那一侧——`validateFixedColumns()` 已经保证
每个声明的固定列都在表头里找到了列号。这些分支留着是为了防御"VO 声明与表头映射不一致"，不是可达路径。

`ExcelImportIT` 的 xlsx 是现场造的（`XlsxFixtures` 用 FastExcel 写字节流再上传），不放 `src/test/resources` 里的二进制夹具——打开 diff 看不见改了什么，加一列还得找工具重新生成。

## 8. 踩过的坑

- **POI 的异常也是 `IllegalArgumentException`**：`UnsupportedFileFormatException`、`EmptyFileException` 都继承它，
  按父类型"原样回显消息"就会把 `No valid entries or contents found, this is not a valid OOXML…` 端给用户。
  给"我们自己的错误"单独一个类型（`ExcelImportException`），处理器只认它。
- **`NumberFormatException` 也是 `IllegalArgumentException`**：`Long.parseLong("1.0")` 抛的它会被
  `handleBadRequest` 当成"给用户看的消息"原样回显（`For input string: "1.0"`），状态码对、消息不能用。
  改数字解析时不要只看"是不是 IllegalArgumentException"，要想清楚**这条消息是否配得上"给用户看"**。
- **`surefire` 不跑 `*IT`**：父 POM 里 `<exclude>**/*IT.java</exclude>`，`mvn test` 里集成测试是 0 条，必须 `-Pintegration` 走 failsafe。
- **导出读回来第一行是数据不是表头**：`headRowNumber(1)` 会跳过表头，想断言动态列名得用 `headRowNumber(0)` 连表头一起读。
- **`FastExcelFactory.read(...).sheet(0)` 是按索引不是按名字**：模板改了 sheet 顺序就会读错表。这里是刻意的——导入接口约定"第一个 sheet"。
- **`spring-boot-starter-validation` 不能靠传递**：整改前 pom 里没有它，依赖树里能看见 `4.2.0:compile`，是经 `asura-common` 带进来的。`asura-common` 哪天不用了，这个模块的 `@NotBlank` 会全部静默失效。现在显式声明。
- **`annotationProcessorPaths` 是整份覆盖**：父 POM 已声明该列表（只含 lombok），子模块要加 `spring-boot-configuration-processor` 时必须把 lombok 也再写一遍，否则 `@Slf4j` 全没了。
- **`@Valid` 加在没有 `@RequestBody` 的参数上是空的**：`ExportController` 原来有 `@Valid DynamicFieldObjectPageReqVO pageReqVO`，方法体里一次都没用过，Spring 也不会去校验它。
- **失败时把 `e.getMessage()` 返回给调用方**等于泄漏类名、路径、SQL。兜底处理器现在只回固定文案，堆栈留日志。
- **错误响应返回 `Map` 时，它自己也要过内容协商**：`Accept: application/xml` 打 405 → 405 + 空 body；
  `Accept: text/html` 打未知路径 → Boot 的 Whitelabel HTML 页。写错误处理器就返回
  `ResponseEntity<byte[]>` 并显式定 `application/json`，字节数组不再协商，body 一定有内容。
  这个问题静态扫描看不出来（handler 明明接住了），只有换着 `Accept` 真打才会暴露。
- **声明 multipart 但 boundary 对不上，Tomcat 不抛"解析失败"**：它解析出 0 个 part，
  Spring 报的是 `MissingServletRequestPartException`（"缺少必要参数：file"）。
  想在测试里造 `MultipartException` 只能直接调处理器或用没带 multipart 的请求。
- **`HttpStatus.PAYLOAD_TOO_LARGE` 在 Spring 7 已废弃**：编译会给出 deprecation 警告，
  新名字是 `CONTENT_TOO_LARGE`（状态码仍是 413）。
- **`MultipartException` 与"缺 `file` 参数"是两种异常**：拿 `curl -X POST` 直接打导入接口抛的是前者
  （`Current request is not a multipart request`），multipart 里没带 `file` 抛的是
  `MissingServletRequestPartException`。整改前两者都掉进兜底回 500「服务器内部错误」，
  现在各有一条 400 分支；而 `MaxUploadSizeExceededException` 是 `MultipartException` 的子类，
  413 那条必须一并保住（测试里有回归）。
