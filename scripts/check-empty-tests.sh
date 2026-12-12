#!/usr/bin/env bash
# 检查测试里的空壳用例：方法名为 contextLoads、方法体为空。
#
# 为什么专门查这一个名字：IDEA 的 "New Spring Boot Project" 与 start.spring.io 生成的
# 测试类固定长这样——@SpringBootTest + void contextLoads() {}。它唯一的断言是"上下文能启动"，
# 代价却是每次构建真起一遍容器。TESTING.md 第 7 节把它列为反模式。
#
# 判断口径：方法体里一个语句都没有（只有空白或注释）即算空壳，不限于方法名叫什么；
# 但如果方法里调用了 assert、assertThat、fail 等，就不算——那是有断言的装配测试。
#
# 用法：
#   ./scripts/check-empty-tests.sh            # 全仓扫描
#   ./scripts/check-empty-tests.sh --strict   # 有命中时退出码 1（verify 里用这个）
#   ./scripts/check-empty-tests.sh --list     # 只列出命中的文件:行号
#
# 基线：2026-12 清零，7 个 Asura*ApplicationTests 的空 contextLoads 已删除；
# 所在模块都有真起上下文的 *IT，删掉不损失覆盖。此脚本已接进根 pom 的 verify。

set -uo pipefail

cd "$(dirname "$0")/.." || exit 2

strict=0
list_only=0
for arg in "$@"; do
  case "$arg" in
    --strict) strict=1 ;;
    --list) list_only=1 ;;
    -h|--help) sed -n '2,20p' "$0"; exit 0 ;;
    *) echo "未知参数：$arg" >&2; exit 2 ;;
  esac
done

python3 - "$strict" "$list_only" <<'PY'
import re, sys, pathlib

strict = sys.argv[1] == "1"
list_only = sys.argv[2] == "1"

method_re = re.compile(r'\bvoid\s+(\w+)\s*\([^)]*\)\s*(throws[^{]*)?\{')

hits = []
scanned = 0

for root in sorted(pathlib.Path(".").glob("asura-*/src/test")):
    for path in root.rglob("*.java"):
        scanned += 1
        text = path.read_text(encoding="utf-8", errors="replace")
        if "@Test" not in text:
            continue
        lines = text.splitlines()
        for i, line in enumerate(lines):
            m = method_re.search(line)
            if not m:
                continue
            # 只关心 @Test 标注的方法：往上跳过整个注解块，块里出现过 @Test 才算
            has_test = False
            for j in range(i - 1, max(i - 12, -1), -1):
                s = lines[j].strip()
                if not s:
                    continue
                if s.startswith("@"):
                    if s.startswith("@Test"):
                        has_test = True
                    continue
                break
            if not has_test:
                continue
            # 方法体首行到第一个有效行
            body_start = i + 1
            if lines[i].rstrip().endswith("{}"):
                hits.append((path, i + 1, m.group(1)))
                continue
            body = []
            depth = 1
            for k in range(body_start, len(lines)):
                s = lines[k].strip()
                if not s:
                    continue
                # 注释行整行跳过，不参与括号计数——注释里出现 "{}" 很常见
                if s.startswith("//") or s.startswith("/*") or s.startswith("*"):
                    continue
                if s.startswith("}"):
                    depth -= 1
                    if depth == 0:
                        break
                    continue
                body.append(s)
                break
            if not body:
                hits.append((path, i + 1, m.group(1)))

if list_only:
    for path, lineno, name in hits:
        print(f"{path}:{lineno}: {name}")
    sys.exit(0)

if not hits:
    print(f"空壳测试检查通过：扫描 {scanned} 个测试文件，无空方法体的 @Test。")
    sys.exit(0)

print(f"发现 {len(hits)} 处空壳测试（方法体为空，没有任何断言或调用）：")
for path, lineno, name in hits:
    print(f"  {path}:{lineno}  {name}()")
print("处理方式：删掉，或改成真起上下文并断言装配结果（参考 TESTING.md 第 6 节第 2 条）。")
sys.exit(1 if strict else 0)
PY