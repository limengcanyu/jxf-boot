#!/usr/bin/env bash
# 版本号一致性检查：根 pom 的版本是唯一真值，76 个 pom 与文档里的版本字面量都必须跟它一致。
#
# 背景：发版是手工批改——`<版本>-SNAPSHOT` → `<版本>`、文档里的 jar 名、README 的版本行，
# 一次动 130 多个文件。漏一处不会让构建变红，只会让读者照抄的命令指向一个不存在的 jar：
# asura-auto-configuration 的 README 就曾把 `-1.6.0-exec.jar` 留到 1.6.10，因为
# `-exec.jar` 这种带 classifier 的写法没被批改脚本覆盖。
#
# 判定（真值 V = 根 pom 的 <version>）：
#   1) 每个模块 pom 的 <parent><version> == V（模块自身声明 <version> 时也要 == V）
#   2) 文档里 `asura-xxx-<ver>(-exec)?.jar` 的版本段 == V
#   3) 文档里 `版本 \`<ver>\`` 这种"当前版本"声明 == V
#   4) 文档里出现的 `x.y.z-SNAPSHOT`（本仓库只用一个 SNAPSHOT 版本）== V
#
# 不查的地方（是历史记录，本来就该保留旧版本号）：
#   - `MODULE_REVIEW.md`（4.6.N 条目只增不改）
#   - `docs/history/**`（归档卷）
#   - `docs/testing/MODULE-NOTES.md`（冻结笔记）
#   - `tag vX.Y.Z` 这种"上一版发布"的说法
#
# 用法：
#   ./scripts/check-version-consistency.sh            # 报告模式，只列问题
#   ./scripts/check-version-consistency.sh --strict   # 有问题即退出码 1
#
# 退出码：0 一致；1 不一致（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

NS = {'m': 'http://maven.apache.org/POM/4.0.0'}

args = sys.argv[1:]
strict = '--strict' in args

HISTORICAL = {'MODULE_REVIEW.md', 'docs/testing/MODULE-NOTES.md'}
HISTORICAL_PREFIX = ('docs/history/',)

JAR = re.compile(r'asura-[a-z0-9.\-]+?-(\d+\.\d+\.\d+(?:-SNAPSHOT)?)(?:-[a-z]+)?\.jar')
CUR_VER = re.compile(r'版本\s*`([0-9][^`]*)`')
SNAPSHOT = re.compile(r'\b(\d+\.\d+\.\d+-SNAPSHOT)\b')


def read_version(path):
    root = ET.parse(path).getroot()
    node = root.find('m:version', NS)
    return node.text.strip() if node is not None and node.text else None


def text(node):
    return node.text.strip() if node is not None and node.text else None


v = read_version('pom.xml')
if not v:
    print('✗ 根 pom 没有 <version>')
    sys.exit(1)

problems = []


def bad(where, got, why):
    problems.append(f'✗ {where}：{why}（实际 {got}，应为 {v}）')


# --- 1) 模块 pom ---
root_pom = ET.parse('pom.xml').getroot()
modules = [text(m) for m in root_pom.findall('m:modules/m:module', NS)]
for mod in modules:
    pom = os.path.join(mod, 'pom.xml')
    if not os.path.exists(pom):
        bad(pom, '缺失', '根 pom 列了这个模块，但目录下没有 pom.xml')
        continue
    node = ET.parse(pom).getroot()
    pv = text(node.find('m:parent/m:version', NS))
    if pv != v:
        bad(f'{pom} <parent><version>', pv, '模块父版本没跟上根版本')
    own = text(node.find('m:version', NS))
    if own is not None and own != v:
        bad(f'{pom} <version>', own, '模块自己声明的版本 ≠ 根版本')

# --- 2~4) 文档 ---
for f in sorted(glob.glob('**/*.md', recursive=True)):
    if f in HISTORICAL or f.startswith(HISTORICAL_PREFIX):
        continue
    for lineno, line in enumerate(open(f, encoding='utf-8'), 1):
        # "上一版发布为 tag `v1.6.9`" 是合法旧值：只把这个 tag 片段遮掉，不整行跳过——
        # 否则 `版本 `1.6.9`（上一版… tag `v1.6.9`）` 这种同处一行的"当前版本"就永远查不到。
        line = re.sub(r'`v\d+\.\d+\.\d+[^`]*`', '`v…`', line)
        for m in JAR.finditer(line):
            if m.group(1) != v:
                bad(f'{f}:{lineno}', m.group(0), 'jar 名里的版本 ≠ 当前版本')
        for m in CUR_VER.finditer(line):
            got = m.group(1).strip()
            if re.match(r'^\d+\.\d+\.\d+', got) and got != v:
                bad(f'{f}:{lineno}', got, '"当前版本"声明 ≠ 根版本')
        for m in SNAPSHOT.finditer(line):
            if m.group(1) != v:
                bad(f'{f}:{lineno}', m.group(1), '残留别的 SNAPSHOT 版本')

print(f'根 pom 版本（唯一真值）：{v}')
print(f'模块：{len(modules)} 个 pom 已核对；文档：全仓 *.md（跳过历史记录）')
if problems:
    for p in problems:
        print(p)
    print(f'✗ 版本不一致 {len(problems)} 处')
    sys.exit(1 if strict else 0)
print('✓ 版本一致：pom 与文档都跟根 pom 对齐')
PY
