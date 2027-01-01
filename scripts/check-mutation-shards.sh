#!/usr/bin/env bash
# 变异测试的"跑没跑全"检查：CI 分片不许漏片，白名单与基线不许脱节。
#
# 背景（4.6.338）：变异测试（断言强度）在 CI 上按 3 个分片并行跑，
# matrix 写的是 `shard: ['1/3', '2/3', '3/3']`，脚本按白名单顺序轮转分配。
# 这套机制有三处**测试全绿也发现不了**的失效形态：
#
#   1. 漏片：有人给 matrix 加一片（1/4、2/4、3/4）却忘了第 4 片，或者手写错成
#      ('1/3', '2/3', '2/3')——剩下的模块从此不跑变异测试，而四个 job 全绿、run 全绿。
#      受害模块的断言强度静默下降，下一轮谁也不知道它上次是什么时候跑的。
#   2. 分片口径不一致：某片写 `1/3`、另一片写 `2/4`，轮转基数不同，模块会重叠或漏掉。
#   3. 白名单与基线脱节：`mutation-check.sh` 里的 `MODULES` 是"要跑变异的模块"，
#      `mutation-baseline.txt` 是"每个模块的得分下限"。加模块只动了一边，或者
#      删模块只删了基线——前者该模块得分掉下来没人管（没有基线可比），
#      后者基线留着一条永远不跑的死条目（下次同名模块回来会直接继承旧下限）。
#
# 判定四条：
#   A) `ci.yml` 里的分片规格必须自洽：分母 n 全部相同，分子恰好是 1..n 且不重复。
#   B) 按轮转算法复刻各片，并集必须等于白名单全集、无重复、每片非空。
#   C) 白名单里的每个模块都必须在 `mutation-baseline.txt` 有数据行（有基线可比）。
#   D) `mutation-baseline.txt` 的每个模块都必须在白名单里（没有死条目）。
#
# 自检：白名单 < 20 个模块、解析不到 matrix 分片、基线数据行 < 20 → 报错，
# 否则 ci.yml 或脚本一改写法，本检查会"全部通过"。
#
# 用法：
#   ./scripts/check-mutation-shards.sh             # 报告模式
#   ./scripts/check-mutation-shards.sh --strict     # 有问题即退出码 1
#
# 退出码：0 分片覆盖完整且白名单与基线同一集合；1 有问题（仅 --strict）。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import os
import re
import sys

args = sys.argv[1:]
strict = '--strict' in args

CI = '.github/workflows/ci.yml'
MUT = 'scripts/mutation-check.sh'
BASELINE = 'scripts/mutation-baseline.txt'

problems = []


def read(path):
    if not os.path.isfile(path):
        problems.append(f'{path} 不存在')
        return ''
    return open(path, encoding='utf-8').read()


ci_text = read(CI)
mut_text = read(MUT)
base_text = read(BASELINE)
if problems:
    for p in problems:
        print(f'✗ {p}')
    sys.exit(1 if strict else 0)

# ---- 白名单：mutation-check.sh 里的 MUTATION_MODULES=( ... ) ----
m = re.search(r'^MUTATION_MODULES=\((.*?)^\)', mut_text, re.S | re.M)
if not m:
    print('✗ 自检失败：在 mutation-check.sh 里找不到 MUTATION_MODULES=( ... ) 数组，解析规则可能失效了')
    sys.exit(1)
whitelist = [x.strip() for x in m.group(1).split() if x.strip() and not x.strip().startswith('#')]
if not all(re.fullmatch(r'asura-[a-z0-9-]+', x) for x in whitelist):
    bad = [x for x in whitelist if not re.fullmatch(r'asura-[a-z0-9-]+', x)][:5]
    print(f'✗ 自检失败：白名单里出现非模块名的条目（{bad}），解析规则可能失效了')
    sys.exit(1)
if len(whitelist) < 20:
    print(f'✗ 自检失败：白名单只解析出 {len(whitelist)} 个模块（<20），解析规则可能失效了')
    sys.exit(1)
if len(set(whitelist)) != len(whitelist):
    dup = sorted({x for x in whitelist if whitelist.count(x) > 1})
    problems.append(f'mutation-check.sh 白名单里有重复模块：{", ".join(dup)}')

# ---- 分片规格：优先取 matrix 的 shard 列表，其次取命令行的 --shard 字面量 ----
specs = re.findall(r'^\s*shard:\s*\[(.*?)\]', ci_text, re.M)
shards = []
if specs:
    for chunk in specs:
        shards += re.findall(r"['\"](\d+/\d+)['\"]", chunk)
else:
    shards = re.findall(r'--shard\s+"?(\d+/\d+)"?', ci_text)

if not shards:
    print('✗ 自检失败：ci.yml 里既没找到 matrix 的 shard 列表，也没找到 --shard 字面量')
    sys.exit(1)

dens = set()
nums = []
for s in shards:
    i, n = s.split('/')
    dens.add(int(n))
    nums.append((int(i), int(n)))

if len(dens) != 1:
    problems.append(
        f'ci.yml 的分片分母不一致：{"、".join(sorted(s for s in shards))}'
        f'——轮转基数不同，模块会重叠或漏掉')
else:
    n = dens.pop()
    if len(nums) != n:
        problems.append(f'ci.yml 声明 {n} 片，实际只配了 {len(nums)} 个分片 job'
                        f'（{"、".join(f"{i}/{d}" for i, d in nums)}）：漏掉的模块从此不跑变异测试')
    got = sorted(i for i, _d in nums)
    want = list(range(1, n + 1))
    if got != want:
        missing = [f'{i}/{n}' for i in want if i not in got]
        dup = sorted({i for i in got if got.count(i) > 1})
        if missing:
            problems.append(f'缺少分片：{"、".join(missing)}——这些片里的模块不会跑变异测试，'
                            f'而所有 job 都会是绿的')
        if dup:
            problems.append(f'重复的分片：{"、".join(f"{i}/{n}" for i in dup)}——重复跑不会带来覆盖')
    # B) 复刻轮转，确认并集 = 白名单全集
    buckets = {i: [mod for idx, mod in enumerate(whitelist) if idx % n == i - 1] for i in range(1, n + 1)}
    empty = [f'{i}/{n}' for i, mods in buckets.items() if not mods]
    if empty:
        problems.append(f'分片 {"、".join(empty)} 分不到任何模块（白名单 {len(whitelist)} 个，分 {n} 片）')
    covered = [mod for mods in buckets.values() for mod in mods]
    if len(covered) != len(set(covered)):
        problems.append('轮转分配出现重叠：同一模块会跑两个分片')
    lack = sorted(set(whitelist) - set(covered))
    if lack:
        problems.append(f'轮转并集缺模块：{"、".join(lack)}')

# ---- C/D) 白名单 ↔ 变异基线必须同一集合 ----
base_mods = []
for line in base_text.splitlines():
    line = line.strip()
    if not line or line.startswith('#'):
        continue
    base_mods.append(line.split('\t')[0].strip())
if len(base_mods) < 20:
    print(f'✗ 自检失败：mutation-baseline.txt 只解析出 {len(base_mods)} 行数据（<20），可能被误删')
    sys.exit(1)

no_base = sorted(set(whitelist) - set(base_mods))
if no_base:
    problems.append(
        f'{", ".join(no_base)}：在白名单里要跑变异测试，但 mutation-baseline.txt 没有它的得分行'
        f'——跑完也无法比较，得分掉了没人知道')
orphan = sorted(set(base_mods) - set(whitelist))
if orphan:
    problems.append(
        f'{", ".join(orphan)}：mutation-baseline.txt 里有，但不在白名单里'
        f'——这条基线永远不会被验证（同名模块以后回来会直接继承旧下限）')

print(f'白名单 {len(whitelist)} 个模块；ci.yml 分片 {"、".join(shards)}；'
      f'变异基线 {len(base_mods)} 行')

if problems:
    print(f'\n问题 {len(problems)} 处：')
    for p in problems:
        print(f'  - {p}')
    print('\n修法：分片的分子要凑齐 1..n 且分母一致；加/删模块时 '
          '`scripts/mutation-check.sh` 的 MODULES 与 `scripts/mutation-baseline.txt` 必须同步。')
    sys.exit(1 if strict else 0)

print('✓ 分片覆盖完整（并集 = 白名单全集），白名单与变异基线同一集合')
sys.exit(0)
PY
