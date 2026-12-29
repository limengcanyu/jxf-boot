# asura-common

跨模块共享的最小公共类型：动态列表格的数据载体 + URL 编码工具。库模块，不单独启动。

## 1. 这个模块解决什么问题

导出"固定三列 + 按零件号动态展开"的表格时，最麻烦的不是写 Excel，而是先把数据结构化：

- 有哪些动态列——要从**所有行**的明细里取并集，去重、排序，否则每次导出列顺序都不一样；
- 表头怎么拼——前三列固定，后面按上一步的结果追加；
- 数据行怎么对齐——某一行没有某个零件，要补空，不能错位。

这三个问题跟 Excel 库无关，`asura-fastexcel`、`asura-poi`（已删除）以及将来任何导出实现都要用，所以放在公共模块里做成三个纯函数。

## 2. 运行前提

不需要运行前提，库模块。唯一的下游是 `asura-fastexcel`：

```xml
<dependency>
    <groupId>io.github.jiangxingfeng</groupId>
    <artifactId>asura-common</artifactId>
</dependency>
```

看一眼效果：

```bash
mvn -pl asura-fastexcel -am clean package -DskipTests=true
java -jar asura-fastexcel/target/asura-fastexcel-1.6.10-SNAPSHOT.jar --server.port=8150
curl -o /tmp/export.xlsx "http://localhost:8150/export/export-excel"
```

## 3. 接口

| 类型 | 方法 | 说明 |
| --- | --- | --- |
| `DynamicFieldObjectRespVO` | `getDynamicFieldList(List<VO>)` | 取所有行的零件号并集，去重 + 字典序；返回可修改列表 |
| `DynamicFieldObjectRespVO` | `getHead(List<String>)` | 拼表头：`项目` / `阶段` / `标识` + 动态列；列名为 `null` 时给空表头 |
| `DynamicFieldObjectRespVO` | `getData(List<String>, List<VO>)` | 按列顺序拼数据行，缺的列填空串 |
| `HttpUtils` | `encodeUtf8(String)` | UTF-8 百分号编码，空格编码成 `%20` |

三个方法都接受 `null`（包括列表里的 `null` 行、`null` 列名），输入为空时返回空集合；`encodeUtf8(null)` 抛带 `value` 信息的 `NullPointerException`。

## 4. 类与约定

```
org.asura.common
├── util
│   └── HttpUtils                      URL 编码，仅此一个方法
└── vo
    ├── DynamicFieldObjectRespVO       一行：项目 / 阶段 / 标识 + 明细；三个静态纯函数在这一类里
    ├── DynamicFieldObjectQuantityRespVO   明细：零件号 + 数量
    └── DynamicFieldObjectPageReqVO    查询条件：项目 / 阶段
```

约定：

- `*VO` 只放字段，行为只能是**无状态纯函数**，不持有 Spring bean、不查库；
- 数据行的前三个元素永远是 `项目`、`阶段`、`标识`，与 `getHead` 的顺序绑定，改一个必须同时改另一个；
- 缺列填 `""` 而不是 `null`——`null` 在部分 Excel 实现里会跳过单元格，`""` 会写出一个空单元格，下游解析器行为更一致。

## 5. 关键实现说明

**为什么三个方法都判空。** 原来的 `getData` 是唯一的例外：`getDynamicFieldList` 和 `getHead` 都判了，`getData` 直接 `for`，两个参数哪个传 `null` 都 NPE。同一类里两种风格，调用方没法预判，只能处处包 `try`。现在三个方法统一：空进空出。

**返回列表的可变性必须一致。** 原来有数据时走 `stream().toList()`（不可变），没数据时走 `new ArrayList<>()`（可变）。调用方追加一列时，会随"有没有数据"随机抛 `UnsupportedOperationException`——最难查的那种，数据和代码看起来都没问题。现在两条路径都返回 `ArrayList`。

**重复零件号先到先得。** 同一行里同一个零件号出现两次（BOM 数据脏），`Collectors.toMap` 的合并函数保留第一条，后面的静默丢弃，不抛异常也不覆盖。导出是只读场景，为一行脏数据让整张表导不出来不划算。

**`encodeUtf8` 为什么要把 `+` 换回 `%20`。** `URLEncoder.encode` 是 `application/x-www-form-urlencoded` 编码，空格编码成 `+`。用在 `Content-Disposition: attachment;filename=` 里时，浏览器不认识 `+` 是空格，会把加号原样写进文件名——"动态 导出.xlsx" 下载下来叫"动态+导出.xlsx"。换回 `%20` 之后两个场景（URL 片段、文件名）都正确。

**演示数据挪走了。** 原来 `DynamicFieldObjectRespVO` 里有个 `getBiwSysVehicleBomRespVOList()`，硬编码 `project001`/`biw001` 两行假数据，占了这个类一半的篇幅，还带着一段注释掉的死代码。它是给 `ExportController` 点的"示例导出"按钮用的，属于演示数据，不属于公共类型。现在挪到 `asura-fastexcel` 的 `sample.DynamicColumnSampleData`：假数据待在演示模块里，公共模块里没有业务痕迹。

**UUID v7 的生成器必须全进程共用一个。** `Generators.timeBasedEpochGenerator()` 每次调用都 `new` 一个
`TimeBasedEpochGenerator`，而"同一毫秒内单调递增"这件事全靠实例里的 `_lastTimestamp` + `_lastEntropy`：
实例是新的，序号就退回随机。原来的实现在 `generate()` 里现取现用，实测连续 2000 次有 **1010 次**相邻倒序——
也就是说"生成即有序、适合做数据库主键"这个卖点有一半是假的，按 id 排序会乱、分页会漏。
现在提成 `private static final TimeBasedEpochGenerator GENERATOR`。生成器内部自带锁，静态复用线程安全。

**`parseTimestamp` 只认 v7。** 非 v7 的 UUID 前 48 位不是时间戳，右移出来是个能通过编译、能存进数据库、
但毫无意义的数字（v4 实测解析成 `218215636768815`，约合公元 8885 年）。原实现只在 javadoc 里写了
"必须传 v7"，代码里照样静默返回。现在先 `isVersion7` 校验，不符合直接抛 `IllegalArgumentException`——
静默脏数据比崩溃难查得多。

**两个校验器对 `null` 的口径统一了。** `UlidGenerator.isValid(null)` 一直返回 `false`，
而 `UuidV7Utils.isValidV7String(null)` 会漏出 `NullPointerException: Cannot invoke "String.length()" because "name" is null`
（`UUID.fromString` 抛的是 NPE，原代码只 catch 了 `IllegalArgumentException`）。同一个包里的两个"这个串合法吗"，
一个 `false` 一个崩，调用方没法写。现在都返回 `false`；而 `isVersion7(UUID)` 收的是已解析好的对象，
`null` 属于调用方写错，改成 `requireNonNull(uuid, "uuid")`，报错直接说是哪个参数。

**ULID 校验改成不区分大小写。** Crockford Base32 解码时大小写等价，`Ulid.from()` 也照收小写，
但原来的正则只认大写——于是 `parse(lowercase)` 能跑、`isValid(lowercase)` 说非法。别的系统吐小写 ULID
（不少 JS 实现直接 `toLowerCase()`）时，调用方按 `isValid` 校验就会把合法数据当脏数据丢掉。
现在正则加 `CASE_INSENSITIVE`，`i / l / o / u` 的大小写仍然都被拒。

**解析入口现在自己也校验了。** 上一轮把 `isValid` 改成了大小写不敏感、能识别溢出，
但 `parse` / `parseInstant` 里还是直接 `Ulid.from(ulid)`——于是出现一个很别扭的状态：
`isValid("IIIIIIIIIIIIIIIIIIIIIIIIII")` 返回 `false`，可 `parse` 对同一个串给出 **公元 3120 年**。
`Ulid.from` 只保证"能按 Crockford Base32 凑出 128 位"，不保证输入是 ULID，也不会抛异常。
现在三个解析入口统一走 `requireValid`，非法输入抛 `IllegalArgumentException`（消息带原值），
"校验器说非法、解析器照样给值"这种情况不会再出现。

**`generate` 越界时给得出边界。** ULID 的时间戳只有 48 位，1970 以前和 10889 年以后都放不下。
`ulid-creator` 的原话是 `Invalid time value`——看不出是哪个值越界，也不知道边界在哪，排查时只能猜。
现在包装成 `时间超出 ULID 可表示范围（1970-01-01 00:00 UTC 至 10889-08-02）: 1800-01-01T00:00 @ UTC`，
原始异常用 `cause` 保留。

**UUID 字符串校验必须是"规范形式"，不能只比版本位。** `UUID.fromString` 比名字看起来宽松得多：它接受
`"1-1-1-1-1"` 这种横线乱放、每组位数不足的写法，`"0-0-7000-8000-0"` 会被解析成
`00000000-0000-7000-8000-000000000000`——版本位恰好是 7。只比版本位，这个 **17 个字符**的串就被判成
"合法的 v7 UUID"：存进 `varchar(36)` 的是它、发给别的服务是另一个值、按它查库永远查不到。
现在解析后要求 `uuid.toString()` 与入参（忽略大小写）往返一致，也就是 36 字符、`8-4-4-4-12` 的规范布局；
大写仍然照收。

**表头对 `null` 列名的口径和 `getData` 对齐了。** `getHead` 里是 `List.of(column)`，列名传 `null` 时
`List.of` 直接抛 NPE——整张表导不出来；而 `getData` 对同一个 `null` 列名只是查不到值、落空串。
两个方法对同一种输入一个崩一个照常，正是本模块 README 第 8 节第 1 条警告过的"按类对齐 `null` 口径"。
现在 `null` 列名给一个空表头，导出继续。

**删掉了 `User`。** `org.asura.common.entity.User`（`name` + `age`）全仓零引用，也没有 `serialVersionUID`。没有消费者的小实体留着只会让人以为它是某种约定。

## 6. 配置项

无。

## 7. 测试

```bash
mvn -pl asura-common -am test
```

50 条单元用例，不带 Spring 上下文，0.4 秒跑完，行覆盖 91/91 = 100%，分支 44/44 = 100%，方法 24/24：

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `DynamicFieldObjectRespVOTest` | 16 | 取列去重排序、明细为空的行走跳过、两种输入返回同类型列表、表头拼接、缺列填空、`null` 入参、空列表、列表里的 `null` 行跳过、重复零件号先到先得、零件号为 `null` 的明细不挤占列位、数量为 `null` 填空串 |
| `UlidGeneratorTest` | 17 | 26 位长度、时区换算、同一时刻不同时区等价、UTC 反解、小写与混合大小写合法、`i/l/o/u` 大小写都拒绝、溢出（首位 > 7）、非法字母表、`null`、**解析入口拒绝字母表合法但值非法的串**、解析 `null` 的报错信息、解析拒绝溢出首位、越界时间的边界提示、三个入参的 `null`、加校验后合法往返不变 |
| `UuidV7UtilsTest` | 10 | 版本位、时间戳落在生成窗内、字符串往返、时间戳不倒退、**2000 次连续生成严格递增且不重复**、非 v7 字符串被拒、`isValidV7String(null)` 返回 `false`、**`0-0-7000-8000-0` 这种横线乱放的串被拒（大小写仍收）**、`parseTimestamp` 对 v4/v1 抛异常、`isVersion7(null)` 的报错信息 |
| `HttpUtilsTest` | 4 | 中文编码、空格编码成 `%20`、保留字符编码、`null` 的异常信息 |

几组是**回归测试**，修之前它们是红的：

- `null` 入参三连与"返回列表可修改"——对应上面 `getData` 不判空、`toList()` 不可变两个坑；
- `consecutiveIdsAreMonotonic`——对应生成器每次 `new` 导致的倒序（改成静态实例前，2000 次里 1010 次失败）；
- `parseTimestampRejectsNonV7`——改成抛异常之前的实现会返回公元 8885 年；
- `isValidV7StringRejectsNull`、`acceptsLowercaseBecauseParserDoes`——对应两个校验器口径不一致；
- `parseRejectsUlidThatIsValidAlphabetButIllegalValue`、`generateExplainsOutOfRangeTime`——对应"校验器说非法、
  解析器照样返回 3120 年"和"越界只说 Invalid time value"。

## 8. 踩过的坑

1. **同一个类里两种 `null` 风格。** `getHead(null)` 能跑、`getData(null, rows)` 不能，写在同一个类里，看代码的人只会记住"它判空"，然后在 `getData` 上炸。判空要按方法对齐，不能按类对齐。
2. **`toList()` 返回不可变列表。** Java 16 之后 `Stream.toList()` 很方便，但它是不可变的，和 `new ArrayList<>()` 混用就会出现"同一方法有时能改有时不能改"。要么全可变（`Collectors.toCollection(ArrayList::new)`），要么全不可变并写进文档，不能一半一半。
3. **`URLEncoder.encode` 不是通用 URL 编码。** 名字里没有 `form`，但它就是 form 编码。凡是要拼路径、拼文件名，都得把 `+` 换回 `%20`。
4. **有校验器不代表解析入口在用。** `isValid` 写得再细，`parse` 里绕过它就是零——`Ulid.from` 对含 `I/L/O/U`
   的串不抛异常，直接给出一个"看起来很合理"的时间。这类 bug 的测试要写成**同一个输入同时喂给两个入口**，
   断言"校验说非法"和"解析抛异常"一致；只测 `isValid` 永远发现不了。
5. **第三方异常消息是给别人看的，不是给排查的人看的。** `Invalid time value` 丢掉了越界值、时区和边界，
   调用方只能靠二分法试。包装时三样都要带上：边界、实际值、原始 cause。
6. **公共模块里放演示数据。** 一旦业务字段（`biw` = 白车身零件号）进了 `common`，这个模块就再也没法被别的项目复用了。演示数据只属于演示模块。

7. **`UUID.fromString` 不是格式校验器。** 它按 `-` 切五段、每段最多 16 位十六进制，段长不足照样解析成功（`"1-1-1-1-1"` 也行），所以"能解析 + 版本位是 7"离"这是一个 v7 UUID 串"还差一次规范化往返。这类缺陷的可怕之处是它**通过了**所有看起来合理的断言：版本位对、能存库、能 toString。验证方法只能是拿一个明显不是 UUID 的串去问校验器。
8. **`List.of(x)` 是隐藏的 `null` 检查。** 它比 `Arrays.asList` / `Collections.singletonList` 严格得多，元素为 `null` 直接 NPE——在拼表头、拼一行数据这种"元素来自数据库、可能为 null"的地方，这个 NPE 会在最不该出错的时候出现（导出 1000 行数据，第 837 行有个 null 列名）。
