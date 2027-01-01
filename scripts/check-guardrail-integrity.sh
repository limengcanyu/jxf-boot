#!/usr/bin/env bash
# 守门体系自身的完整性（第 19 项结构校验）。
#
# 背景：前面十几项检查校验的是"代码/文档/测试"，而**体检器自己**靠三条人工约定活着：
#   1. scripts/ 下每个脚本都要被某个入口调用（healthcheck / release-check / it-check / ci.yml / 其它脚本）；
#   2. healthcheck.sh 的全仓分支与单模块分支要跑同一批项（新增一项时两处都要加）；
#   3. ci.yml 里 `run:` 引用的脚本要真的存在。
# 这三条漏掉的后果**不是变红，而是看起来更绿**：
#   - 新增脚本忘了接入 → 脚本永远不被执行，体检照样 PASS；
#   - 只往全仓分支加项 → `healthcheck.sh <模块>` 少跑一项，照样打印 PASS n / FAIL 0；
#   - CI 引用改名的脚本 → 红在与改动无关的地方，排查成本高。
#
# 判定：
#   A. 孤儿脚本：scripts/*.sh（除三个入口）必须出现在某个入口或其它脚本的正文里；
#   B. 两分支一致：单模块分支的项集合（去掉 [全仓项] 标签、NO_TEST 变体归一）
#      必须等于全仓分支项集合，唯一例外是"依赖最新版"（只挂在 --with-deps 下）；
#   C. CI 可达：ci.yml 里出现的 scripts/*.sh 都必须存在。
#
# 自检（避免"全部通过"是假的）：脚本少于 10 个、healthcheck 两个分支解析出的项少于 5 个、
#   或 ci.yml 里一个脚本都找不到，一律报错退出。
#
# 用法：check-guardrail-integrity.sh [--strict]

set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

strict=0
for arg in "$@"; do
    case "$arg" in
        --strict) strict=1 ;;
        --quiet) quiet=1 ;;
        --help|-h)
            awk 'NR>1 && /^#/ {sub(/^# ?/, ""); print; next} NR>1 {exit}' "$0"
            exit 0
            ;;
        *)
            echo "未知参数：${arg}（支持 --strict / --quiet）" >&2
            exit 2
            ;;
    esac
done
quiet=${quiet:-0}

python3 - "$strict" "$quiet" <<'PY'
import os, re, sys, glob

strict = sys.argv[1] == '1'
quiet = sys.argv[2] == '1'
problems = []

def report(msg):
    problems.append(msg)
    if not quiet:
        print('  ' + msg)

scripts = sorted(os.path.basename(p) for p in glob.glob('scripts/*.sh'))
if len(scripts) < 10:
    print(f'自检失败：scripts/ 下只有 {len(scripts)} 个脚本，路径不对？', file=sys.stderr)
    sys.exit(1)

ENTRIES = ['scripts/healthcheck.sh', 'scripts/release-check.sh', 'scripts/it-check.sh']
CI = '.github/workflows/ci.yml'
for e in ENTRIES + [CI]:
    if not os.path.exists(e):
        print(f'自检失败：入口文件 {e} 不存在，判定依据不成立', file=sys.stderr)
        sys.exit(1)

# ---- A. 孤儿脚本 ----
entry_body = ''
for e in ENTRIES + [CI]:
    entry_body += open(e, encoding='utf-8').read()
other_body = ''
for p in glob.glob('scripts/*.sh'):
    if p in ENTRIES:
        continue
    other_body += open(p, encoding='utf-8').read()

for s in scripts:
    if s in ('healthcheck.sh', 'release-check.sh', 'it-check.sh'):
        continue
    if s in entry_body or s in other_body:
        continue
    report(f'scripts/{s} 没被任何入口调用（写了不跑：healthcheck / release-check / it-check / ci.yml / 其它脚本都没提到它）')

# ---- B. healthcheck 两个分支的项集合 ----
hc = 'scripts/healthcheck.sh'
lines = open(hc, encoding='utf-8').read().split('\n')
# 文件里有多个 `if [[ -z "$MODULE" ]]` 块（第一个只是打印标题），
# 取"全仓段 run_check 条数最多"的那一组——4.6.329 踩过同样的坑。
starts = [i for i, ln in enumerate(lines)
          if re.search(r'if \[\[\s+-z\s+"\$MODULE"\s+\]\];\s*then', ln)]
if not starts:
    print('自检失败：healthcheck.sh 里找不到 `if [[ -z "$MODULE" ]]; then`，分支解析失效', file=sys.stderr)
    sys.exit(1)

def parse_block(start):
    depth = 1
    a, b = [], []
    cur = a
    for ln in lines[start + 1:]:
        t = ln.strip()
        if re.match(r'if \[', t) or re.match(r'if \[\[', t) or t.startswith('if '):
            depth += 1
        elif t == 'fi':
            depth -= 1
            if depth == 0:
                break
        if depth == 1 and t == 'else':
            cur = b
            continue
        m = re.search(r'run_check\s+"([^"]+)"', ln)
        if m:
            cur.append(m.group(1))
    return a, b

seg_full, seg_single = [], []
for st in starts:
    a, b = parse_block(st)
    if len(a) > len(seg_full):
        seg_full, seg_single = a, b

if len(seg_full) < 5 or len(seg_single) < 5:
    print(f'自检失败：全仓分支 {len(seg_full)} 项、单模块分支 {len(seg_single)} 项，解析规则可能失效了', file=sys.stderr)
    sys.exit(1)

def norm(name):
    n = name.replace('[全仓项]', '')
    n = re.sub(r'（NO_TEST.*?）', '', n)
    n = re.sub(r'\(NO_TEST.*?\)', '', n)
    return n.strip()

full = {norm(x) for x in seg_full}
single = {norm(x) for x in seg_single}
ONLY_FULL = {'依赖最新版'}   # 只挂在 --with-deps 下，单模块分支不跑

for name in sorted(full - ONLY_FULL - single):
    report(f'体检项「{name}」只加了全仓分支，单模块分支缺（`healthcheck.sh <模块>` 会少跑一项）')
for name in sorted(single - full):
    report(f'体检项「{name}」只在单模块分支，全仓分支缺（`healthcheck.sh --all` 会少跑一项）')

# ---- C. ci.yml 引用的脚本存在 ----
ci_text = open(CI, encoding='utf-8').read()
refs = set(re.findall(r'scripts/([a-z0-9._-]+\.sh)', ci_text))
if not refs:
    print('自检失败：ci.yml 里找不到任何 scripts/*.sh 引用，解析规则可能失效', file=sys.stderr)
    sys.exit(1)
for r in sorted(refs):
    if not os.path.exists('scripts/' + r):
        report(f'ci.yml 引用了不存在的脚本 scripts/{r}')

if problems:
    print(f'守门体系完整性检查：{len(problems)} 处缺口。')
    print('  修法：把脚本接进某个入口；体检项两边都加；或把 ci.yml 里的脚本名改对。')
    sys.exit(1 if strict else 0)

print(f'守门体系完整性检查通过：{len(scripts)} 个脚本全部有入口；'
      f'全仓分支 {len(full)} 项 / 单模块分支 {len(single)} 项一一对应；'
      f'ci.yml 引用 {len(refs)} 个脚本全部存在。')
PY
