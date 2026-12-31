#!/usr/bin/env bash
# 基线 ↔ 模块对齐检查：基线文件里记的模块名必须真实存在，有代码的模块必须有覆盖率基线。
#
# 背景：基线是"棘轮"——只许往好里走，跌了就红。但棘轮是按**模块名**查表的：
#   scripts/mutation-check.sh:  BASE=$(awk -F'\t' -v m="$MOD" '$1 == m {print $2}' ...)
# 查不到就是空字符串，`if [ -n "$BASE" ]` 直接跳过退步校验，只剩 80% 及格线兜着；
# `coverage-summary.sh --check-baseline` 同理。于是模块一旦改名或合并
# （本仓做过 postgres 改名、netty 三合一、redisson 合并、分库分表合并），
# 旧名字那行就成了永远读不到的孤儿，**棘轮静默失效**：分数掉了没人报，
# 而且因为基线里还留着那个名字，看起来"有基线"，比没写更容易让人放心。
#
# 判定（真值 = 根 pom 的 <module> 列表）：
#   1) 每个基线文件里的模块名都必须在根 pom 里（否则是孤儿 → 棘轮失效）
#   2) 有 `src/main/java` 的模块都必须在 coverage-baseline.txt 里（否则没有覆盖率门槛）
#   3) 自检：模块数或基线条数低于下限 → 报错（防止 pom 结构变化后脚本永远通过）
#
# 用法：
#   ./scripts/check-baseline-modules.sh            # 报告模式
#   ./scripts/check-baseline-modules.sh --strict   # 有问题即退出码 1
#
# 退出码：0 对齐；1 有孤儿/缺口（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import glob
import os
import sys
import xml.etree.ElementTree as ET

NS = {'m': 'http://maven.apache.org/POM/4.0.0'}
MIN_MODULES = 60          # 现在 75 个；掉到 60 以下说明 pom 结构被改坏了

BASELINES = [
    ('scripts/coverage-baseline.txt', '覆盖率基线'),
    ('scripts/mutation-baseline.txt', '变异基线'),
    ('scripts/mutation-equivalents.txt', '等价变异登记'),
    ('scripts/smoke-baseline.txt', '启动冒烟名单'),
    ('scripts/test-hygiene-baseline.txt', '测试卫生存量'),
]

strict = '--strict' in sys.argv[1:]

modules = [m.text.strip() for m in ET.parse('pom.xml').getroot().findall('m:modules/m:module', NS)]
modset = set(modules)
with_code = [m for m in modules if glob.glob(f'{m}/src/main/java/**/*.java', recursive=True)]

problems = []
if len(modules) < MIN_MODULES:
    problems.append(f'根 pom 只有 {len(modules)} 个 <module>（下限 {MIN_MODULES}），'
                    f'解析大概率失效或 pom 被改坏')

print(f'模块：{len(modules)} 个，其中有 main 代码 {len(with_code)} 个')

coverage_names = set()
for path, label in BASELINES:
    if not os.path.isfile(path):
        problems.append(f'{path}（{label}）不存在')
        continue
    names = []
    for line in open(path, encoding='utf-8'):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        names.append(line.split()[0])
    orphan = sorted({n for n in names if n not in modset})
    print(f'{label}：{path} {len(names)} 条，孤儿 {len(orphan)} 个')
    for o in orphan:
        problems.append(f'{path} 里的 `{o}` 不是根 pom 的模块（改名/合并后残留 → 该模块棘轮静默失效）')
    if path.endswith('coverage-baseline.txt'):
        coverage_names = set(names)

missing = sorted(set(with_code) - coverage_names)
for m in missing:
    problems.append(f'`{m}` 有 main 代码但不在 coverage-baseline.txt（没有覆盖率门槛）')

if problems:
    for p in problems:
        print(f'✗ {p}')
    print(f'✗ 问题 {len(problems)} 处')
    sys.exit(1 if strict else 0)
print(f'✓ 基线全部对齐：{len(coverage_names)} 个模块有覆盖率基线，无孤条目')
PY
