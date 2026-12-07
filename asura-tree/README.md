# asura-tree

扁平列表 ↔ 多根树：建树 + 组合条件查询。

## 结构

| 类 | 职责 |
| --- | --- |
| `domain/TreeNode` | 节点：id、name、type、parentId、children |
| `domain/TreeCriteria` | 查询条件：nameKeyword（模糊）、folderId（子树）、type（精确） |
| `service/TreeBuilder` | 扁平列表建树，处理孤儿、重复 id、环 |
| `service/TreeQueryService` | 先建树再剪枝，返回深拷贝 |
| `web/TreeController` | `GET /api/tree/demo`、`POST /api/tree/query` |

## 建树的三个坑

1. **父节点不存在**：数据删了一半很常见。这里把这类节点按根节点保留，不静默丢弃。
2. **重复 id**：`Collectors.toMap` 遇到重复 key 会直接抛 `IllegalStateException`。这里 `putIfAbsent` 保留第一个并打 warn。
3. **父子成环**：任何遍历都会栈溢出。这里建树时逐节点向上走父链，步数超过节点总数就抛 `IllegalArgumentException`。

排序用 `Collator.getInstance(Locale.CHINA)` 按拼音，而不是 `String.compareTo` 的码点序——码点序下"乙"会排在"甲"前面。

## 查询语义

- 不传条件：返回完整森林。
- `folderId`：只返回该节点子树，文件夹自身保留。
- `nameKeyword` / `type`：逐个节点匹配；文件夹只要自身命中**或有命中的后代**就保留，保证前端拿到的路径是完整的。
- 返回结果是深拷贝，调用方修改不会污染源数据。

## 调用

```bash
mvn -pl asura-tree -am spring-boot:run

curl http://localhost:8080/api/tree/demo
curl -X POST http://localhost:8080/api/tree/query \
  -H 'Content-Type: application/json' \
  -d '{"nameKeyword":"检查单"}'
```

## 与旧实现的关系

原模块有 `tongyi`、`tongyi2`、`doubao`、`custom` 四套并存实现（含一份 `return null` 的半成品），现已合并为上面这一套，`custom` 与三个 demo main 一并删除。

## 测试

```bash
mvn -pl asura-tree -am test
```

纯单元测试 13 条：建树容错 5 条、查询语义 8 条。
