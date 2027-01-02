#!/usr/bin/env bash
# 发版闸门自身的完整性检查：步骤表不许漏判、注释里的数字不许漂。
#
# 背景（4.6.339）：`release-check.sh` 是唯一一次"对外承诺质量"的动作，它把 8 个步骤串起来，
# 每步用 `if 命令; then record PASS …; else record FAIL …; fi` 记一行结论。三处**平时无人核对**
# 的失效形态：
#
#   1. 漏 else：某步写成 `if 命令; then record PASS …; fi` —— 命令失败时这一行根本不出现，
#      汇总表少一行、`FAILED` 还是 0，闸门打印"发版前回归通过"。这比"不查"更坏：
#      表格里看起来每一项都查了。
#   2. 无条件 PASS：`record PASS` 直接写在 if 外面（第 0 步的 Java 就是这样：
#      `record PASS "Java" "${JAVA_VER:-未知}"`，mvn 不可用时表格里仍是"PASS Java 未知"）。
#   3. 注释数字漂移：头注释写着"全仓体检 13 项""baseline 里 21 个模块"，而实际早已是 21 项 / 41 个。
#      这份注释是发版时唯一会被人读的说明，数字错了会让人按错的规模评估风险。
#
# 判定四条：
#   A) 每条 `record PASS` 必须落在 `if` 块内，且该 `if` … `fi` 之间必须有 `record FAIL`
#      （`record()` 函数定义那一行不算）。
#   B) `step "N. …"` 的编号必须从 0 开始连续，且每个 step 到下一个 step 之间至少有一条 `record`。
#   C) 头注释里的四个数字必须与实物一致：体检项数（数 `healthcheck.sh` 全仓分支的 `run_check`，
#      不含 `--with-deps`）、`smoke-baseline.txt` 的模块数、`mutation-check.sh` 白名单模块数。
#   D) `record` 函数必须置 `FAILED=1`，脚本结尾必须 `exit $FAILED`——否则表格红了退出码仍是 0。
#
# 自检：record 行 <8、step <5、四个数字有一个匹配不到 → 报错，避免改写后"全部通过"。
#
# 用法：
#   ./scripts/check-release-gate.sh             # 报告模式
#   ./scripts/check-release-gate.sh --strict     # 有问题即退出码 1

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import os
import re
import sys

strict = '--strict' in sys.argv[1:]
GATE = 'scripts/release-check.sh'
HC = 'scripts/healthcheck.sh'
SMOKE = 'scripts/smoke-baseline.txt'
MUT = 'scripts/mutation-check.sh'

problems = []
for f in (GATE, HC, SMOKE, MUT):
    if not os.path.isfile(f):
        problems.append(f'{f} 不存在')
if problems:
    for p in problems:
        print(f'✗ {p}')
    sys.exit(1 if strict else 0)

lines = open(GATE, encoding='utf-8').read().split('\n')
hc_text = open(HC, encoding='utf-8').read()
smoke_lines = [l for l in open(SMOKE, encoding='utf-8').read().split('\n')
               if l.strip() and not l.strip().startswith('#')]
mut_text = open(MUT, encoding='utf-8').read()


def indent(line):
    return len(line) - len(line.lstrip())


# ---------- 真值：体检项数 ----------
groups, cur = [], []
for line in hc_text.split('\n'):
    # 注释行不打断分组：4.6.341 在两项之间加了一行说明，首版把组切成两段，
    # 于是"体检项数"数出来是 22（真实 23），闸门自己反而先报错。
    if line.strip().startswith('#'):
        continue
    if 'run_check' in line:
        if 'check-deps-latest.sh' in line:
            continue
        cur.append(line)
    else:
        if cur:
            groups.append(cur)
            cur = []
if cur:
    groups.append(cur)
if not groups:
    print('✗ 自检失败：healthcheck.sh 里一条 run_check 都没解析到')
    sys.exit(1)
hc_count = max(len(g) for g in groups)
if hc_count < 10:
    print(f'✗ 自检失败：体检项数只解析出 {hc_count} 条（<10），解析规则可能失效了')
    sys.exit(1)

# ---------- 真值：冒烟名单 / 变异白名单 ----------
m = re.search(r'^MUTATION_MODULES=\((.*?)^\)', mut_text, re.S | re.M)
if not m:
    print('✗ 自检失败：mutation-check.sh 里找不到 MUTATION_MODULES=( … )')
    sys.exit(1)
mut_count = len([x for x in m.group(1).split() if x.strip() and not x.strip().startswith('#')])

gate_text = '\n'.join(lines)

# ---------- A) record PASS 必须成对 ----------
pass_lines = [(i + 1, l) for i, l in enumerate(lines)
              if 'record PASS' in l and not l.strip().startswith('record()')
              and not l.strip().startswith('#')]
if len(pass_lines) < 8:
    print(f'✗ 自检失败：只解析到 {len(pass_lines)} 条 record PASS（<8），解析规则可能失效了')
    sys.exit(1)

for ln, line in pass_lines:
    ind = indent(line)
    # 向上找最近的 if（缩进不大于本条）
    start = None
    j = ln - 2
    while j >= 0:
        s = lines[j]
        if s.strip().startswith('if ') and indent(s) <= ind:
            start = j
            break
        if s.strip() == 'fi' and indent(s) <= ind:
            break
        j -= 1
    if start is None:
        problems.append(f'{GATE}:{ln} `record PASS` 不在任何 if 块里'
                        f'（无条件记通过：命令失败时这一行照样是 PASS）')
        continue
    has_fail = False
    k = start + 1
    while k < len(lines):
        s = lines[k]
        if 'record FAIL' in s:
            has_fail = True
        if s.strip() == 'fi' and indent(s) <= ind:
            break
        k += 1
    if not has_fail:
        problems.append(f'{GATE}:{ln} 所在的 if 块（第 {start + 1} 行起）没有 `record FAIL`'
                        f'——这一步失败时汇总表少一行，闸门仍判通过')

# ---------- B) step 编号连续 + 每步至少一条 record ----------
steps = [(i + 1, int(mm.group(1))) for i, l in enumerate(lines)
         for mm in [re.match(r'\s*step "(\d+)\.', l)] if mm]
if len(steps) < 5:
    print(f'✗ 自检失败：只解析到 {len(steps)} 个 step（<5），解析规则可能失效了')
    sys.exit(1)

nums = [n for _ln, n in steps]
if nums != list(range(len(nums))):
    problems.append(f'step 编号不连续或重复：{"、".join(str(n) for n in nums)}'
                    f'（应为 0..{len(nums) - 1}）')

for idx, (ln, num) in enumerate(steps):
    end = steps[idx + 1][0] - 1 if idx + 1 < len(steps) else len(lines)
    body = '\n'.join(lines[ln - 1:end])
    if 'record ' not in body:
        problems.append(f'{GATE}:{ln} 第 {num} 步打印了标题，但这一步没有任何 `record`'
                        f'——表面上是一个检查项，实际什么都没判')

# ---------- C) 头注释数字对实物 ----------
def claim(pattern, real, what):
    found = re.findall(pattern, gate_text)
    if not found:
        problems.append(f'{GATE} 注释里找不到"{what}"的数字（模式 {pattern}）——'
                        f'要么注释被删了，要么写法改了，口径检查失效')
        return
    for v in set(found):
        if int(v) != real:
            problems.append(f'{GATE} 注释写"{what} {v}"，实际是 {real}'
                            f'——发版时读到的规模说明是错的')


claim(r'(\d+) 项静态体检', hc_count, '项静态体检')
claim(r'全仓体检 (\d+) 项', hc_count, '全仓体检项数')
claim(r'baseline 里 (\d+) 个模块', len(smoke_lines), 'baseline 模块数')
claim(r'白名单 (\d+) 个模块', mut_count, '变异白名单模块数')

# ---------- D) FAILED 语义 ----------
rec_fn = re.search(r'record\(\)\s*\{(.*?)^\}', gate_text, re.S | re.M)
if not rec_fn or 'FAILED=1' not in rec_fn.group(1):
    problems.append(f'{GATE} 的 `record()` 没有把 FAILED 置 1——表格里全是 FAIL 也可能退出 0')
if not re.search(r'^exit \$FAILED\s*$', gate_text, re.M):
    problems.append(f'{GATE} 结尾没有 `exit $FAILED`——汇总表红了退出码却是 0')

print(f'闸门步骤 {len(nums)} 个（0..{len(nums) - 1}）、record PASS {len(pass_lines)} 条；'
      f'真值：体检 {hc_count} 项 / 冒烟 {len(smoke_lines)} 个模块 / 变异白名单 {mut_count} 个')

if problems:
    print(f'\n问题 {len(problems)} 处：')
    for p in problems:
        print(f'  - {p}')
    print('\n修法：每步都要 `if …; then record PASS …; else record FAIL …; fi`；'
          '注释里的项数/模块数跟着实物改（不用手算，看本脚本打印的真值）。')
    sys.exit(1 if strict else 0)

print('✓ 发版闸门步骤完整（每条 PASS 都有 FAIL 兜底），注释数字与实物一致')
sys.exit(0)
PY
