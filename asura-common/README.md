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
java -jar asura-fastexcel/target/asura-fastexcel-1.3.0-SNAPSHOT.jar --server.port=8150
curl -o /tmp/export.xlsx "http://localhost:8150/export/export-excel"
```

## 3. 接口

| 类型 | 方法 | 说明 |
| --- | --- | --- |
| `DynamicFieldObjectRespVO` | `getDynamicFieldList(List<VO>)` | 取所有行的零件号并集，去重 + 字典序；返回可修改列表 |
| `DynamicFieldObjectRespVO` | `getHead(List<String>)` | 拼表头：`项目` / `阶段` / `标识` + 动态列 |
| `DynamicFieldObjectRespVO` | `getData(List<String>, List<VO>)` | 按列顺序拼数据行，缺的列填空串 |
| `HttpUtils` | `encodeUtf8(String)` | UTF-8 百分号编码，空格编码成 `%20` |

三个方法都接受 `null`，输入为空时返回空集合；`encodeUtf8(null)` 抛带 `value` 信息的 `NullPointerException`。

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

**删掉了 `User`。** `org.asura.common.entity.User`（`name` + `age`）全仓零引用，也没有 `serialVersionUID`。没有消费者的小实体留着只会让人以为它是某种约定。

## 6. 配置项

无。

## 7. 测试

```bash
mvn -pl asura-common -am test
```

15 条纯单元用例，不带 Spring 上下文，0.2 秒跑完：

| 测试类 | 条数 | 覆盖 |
| --- | --- | --- |
| `DynamicFieldObjectRespVOTest` | 11 | 取列去重排序、明细为空的行走跳过、两种输入返回同类型列表、表头拼接、缺列填空、`null` 入参、重复零件号先到先得、数量为 `null` 填空串 |
| `HttpUtilsTest` | 4 | 中文编码、空格编码成 `%20`、保留字符编码、`null` 的异常信息 |

`null` 入参和"返回列表可修改"这两组是**回归测试**：修之前它们是红的，正好对应上面第 5 节的两个坑。

## 8. 踩过的坑

1. **同一个类里两种 `null` 风格。** `getHead(null)` 能跑、`getData(null, rows)` 不能，写在同一个类里，看代码的人只会记住"它判空"，然后在 `getData` 上炸。判空要按方法对齐，不能按类对齐。
2. **`toList()` 返回不可变列表。** Java 16 之后 `Stream.toList()` 很方便，但它是不可变的，和 `new ArrayList<>()` 混用就会出现"同一方法有时能改有时不能改"。要么全可变（`Collectors.toCollection(ArrayList::new)`），要么全不可变并写进文档，不能一半一半。
3. **`URLEncoder.encode` 不是通用 URL 编码。** 名字里没有 `form`，但它就是 form 编码。凡是要拼路径、拼文件名，都得把 `+` 换回 `%20`。
4. **公共模块里放演示数据。** 一旦业务字段（`biw` = 白车身零件号）进了 `common`，这个模块就再也没法被别的项目复用了。演示数据只属于演示模块。