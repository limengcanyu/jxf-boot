#!/usr/bin/env bash
# 覆盖率汇总：把各模块 target/site/jacoco/jacoco.xml 合起来算全局数字，
# 并按行覆盖率升序列出模块，用来回答"哪些模块只有浅层测试"。
#
# 前置：先跑出报告
#   mvn -B verify -Pcoverage                    # 只含单测
#   mvn -B verify -Pcoverage -Pintegration      # 含集成测试（要 Docker）
#
# 用法：
#   ./scripts/coverage-summary.sh                     # 全局 + 全部模块
#   ./scripts/coverage-summary.sh --top 15            # 只看最差的 15 个
#   ./scripts/coverage-summary.sh --min-lines 100     # 忽略代码行少于 100 的模块
#   ./scripts/coverage-summary.sh --fail-under 45      # 全局行覆盖率低于 45% 返回 1
#   ./scripts/coverage-summary.sh --verbose           # 额外打印方法和分支
#   ./scripts/coverage-summary.sh --check-baseline     # 与 scripts/coverage-baseline.txt 比对，
#                                                     # 任一模块跌破基线 0.5 点即返回 1
#   ./scripts/coverage-summary.sh --write-baseline     # 合并写基线（只更新本次有报告的模块，
#                                                     # 保留其它模块的旧值；棘轮：只在确认提升后手工跑）
#   ./scripts/coverage-summary.sh --reset-baseline     # 丢弃旧基线，完全按本次报告重写
#
# 为什么要有基线：全局一个 75% 的门槛挡不住"某个模块从 98% 掉到 80%"——全局还很高，
# 单模块的退化被稀释掉了。基线按模块记数字，只许升不许降。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
exec python3 - "$ROOT" "$@" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET

root = sys.argv[1]
args = sys.argv[2:]

top = None
min_lines = 0
fail_under = None
verbose = False
check_baseline = False
write_baseline = False
reset_baseline = False
tolerance = 0.5
baseline_path = os.path.join(root, 'scripts', 'coverage-baseline.txt')
i = 0
while i < len(args):
    a = args[i]
    if a == '--top':
        i += 1
        top = int(args[i])
    elif a == '--min-lines':
        i += 1
        min_lines = int(args[i])
    elif a == '--fail-under':
        i += 1
        fail_under = float(args[i])
    elif a == '--verbose':
        verbose = True
    elif a == '--check-baseline':
        check_baseline = True
    elif a == '--write-baseline':
        write_baseline = True
    elif a == '--reset-baseline':
        write_baseline = True
        reset_baseline = True
    elif a == '--tolerance':
        i += 1
        tolerance = float(args[i])
    elif a == '--baseline':
        i += 1
        baseline_path = args[i]
    elif a in ('-h', '--help'):
        print(__doc__ if '__doc__' in dir() else '见脚本头部注释')
        sys.exit(0)
    else:
        print(f'未知参数：{a}', file=sys.stderr)
        sys.exit(2)
    i += 1

def counters(report):
    out = {}
    for c in report.findall('counter'):
        out[c.get('type')] = (int(c.get('missed')), int(c.get('covered')))
    return out

rows = []
for name in sorted(os.listdir(root)):
    xml = os.path.join(root, name, 'target', 'site', 'jacoco', 'jacoco.xml')
    if not os.path.isfile(xml):
        continue
    try:
        report = ET.parse(xml).getroot()
    except ET.ParseError as e:
        print(f'跳过无法解析的报告 {name}: {e}', file=sys.stderr)
        continue
    c = counters(report)
    line_m, line_c = c.get('LINE', (0, 0))
    total_line = line_m + line_c
    if total_line == 0:
        continue
    rows.append({
        'module': name,
        'line_m': line_m, 'line_c': line_c, 'line_total': total_line,
        'line_pct': line_c * 100.0 / total_line,
        'branch_m': c.get('BRANCH', (0, 0))[0], 'branch_c': c.get('BRANCH', (0, 0))[1],
        'method_m': c.get('METHOD', (0, 0))[0], 'method_c': c.get('METHOD', (0, 0))[1],
    })

if not rows:
    print('没有找到任何 jacoco.xml。先跑：mvn -B verify -Pcoverage', file=sys.stderr)
    sys.exit(2)

def pct(missed, covered):
    t = missed + covered
    return 0.0 if t == 0 else covered * 100.0 / t

tot_line_m = sum(r['line_m'] for r in rows)
tot_line_c = sum(r['line_c'] for r in rows)
tot_br_m = sum(r['branch_m'] for r in rows)
tot_br_c = sum(r['branch_c'] for r in rows)
tot_me_m = sum(r['method_m'] for r in rows)
tot_me_c = sum(r['method_c'] for r in rows)
total_pct = pct(tot_line_m, tot_line_c)

print('=' * 62)
print(f"全局行覆盖率   {total_pct:6.2f}%   ({tot_line_c} / {tot_line_c + tot_line_m} 行)")
print(f"全局分支覆盖率 {pct(tot_br_m, tot_br_c):6.2f}%   ({tot_br_c} / {tot_br_c + tot_br_m} 分支)")
print(f"全局方法覆盖率 {pct(tot_me_m, tot_me_c):6.2f}%   ({tot_me_c} / {tot_me_c + tot_me_m} 方法)")
print(f"有报告的模块   {len(rows)} 个")
print('=' * 62)

shown = [r for r in rows if r['line_total'] >= min_lines]
shown.sort(key=lambda r: r['line_pct'])
if top:
    shown = shown[:top]

header = f"{'模块':<40} {'行覆盖':>8} {'行数':>7}"
if verbose:
    header += f" {'分支':>8} {'方法':>8}"
print(header)
print('-' * (62 + (18 if verbose else 0)))
for r in shown:
    line = f"{r['module']:<40} {r['line_pct']:7.2f}% {r['line_total']:>7}"
    if verbose:
        line += f" {pct(r['branch_m'], r['branch_c']):7.2f}% {pct(r['method_m'], r['method_c']):7.2f}%"
    print(line)

if min_lines:
    hidden = len(rows) - len(shown)
    if hidden > 0:
        print(f'\n（另有 {hidden} 个模块因代码行数少于 {min_lines} 未列出）')

if fail_under is not None:
    if total_pct + 1e-9 < fail_under:
        print(f'\n✗ 全局行覆盖率 {total_pct:.2f}% 低于门槛 {fail_under}%', file=sys.stderr)
        sys.exit(1)
    print(f'\n✓ 全局行覆盖率 {total_pct:.2f}% 不低于门槛 {fail_under}%')

BASE_HEADER = '''# 模块级覆盖率基线（棘轮）：只许升不许降。
# 口径：仅单测 —— mvn -B verify -Pcoverage -Dtest='!*IT'（不加 -Pintegration）。
#   为什么不用"单测 + IT"：IT 要 Docker、要容器、全仓跑 60-90 分钟，没人会在每次改动后跑；
#   基线是要天天用的地板，必须便宜到随手能跑。含 IT 的高值由 CI 的全局 75% 门槛单独管。
#   反过来也安全：完整口径（含 IT）的覆盖率只会比基线高，比对不会误报下跌。
# 格式：模块<TAB>行覆盖率<TAB>代码行数
# 检查：scripts/coverage-summary.sh --check-baseline [--tolerance 0.5]
# 合并写：scripts/coverage-summary.sh --write-baseline（只更新本次有报告的模块）
# 全量重写：scripts/coverage-summary.sh --reset-baseline
'''

if write_baseline:
    # 合并写：一次构建往往只覆盖一部分模块（只跑了 -pl 某模块），整文件重写会把其它模块的
    # 基线悄悄删掉——下次 --check-baseline 就变成 N/A，看起来"没回退"其实是没在查。
    existing = {}
    if not reset_baseline and os.path.isfile(baseline_path):
        with open(baseline_path, encoding='utf-8') as f:
            for line in f:
                line = line.strip()
                if not line or line.startswith('#'):
                    continue
                parts = line.split('\t')
                if len(parts) >= 3:
                    existing[parts[0]] = (float(parts[1]), int(float(parts[2])))
    current = {r['module']: (r['line_pct'], r['line_total']) for r in rows}
    kept = {m: v for m, v in existing.items() if m not in current}
    merged = {**kept, **current}
    with open(baseline_path, 'w', encoding='utf-8') as f:
        f.write(BASE_HEADER)
        for m in sorted(merged):
            pct_v, total_v = merged[m]
            f.write(f"{m}\t{pct_v:.2f}\t{total_v}\n")
    action = '全量重写' if reset_baseline else '合并写入'
    print(f'\n✓ {action}基线：本次报告 {len(current)} 个模块，保留旧值 {len(kept)} 个，'
          f'共 {len(merged)} 个 → {os.path.relpath(baseline_path, root)}')
    sys.exit(0)

if check_baseline:
    if not os.path.isfile(baseline_path):
        print(f'\n✗ 基线文件不存在：{baseline_path}（先跑 --write-baseline）', file=sys.stderr)
        sys.exit(2)
    base = {}
    with open(baseline_path, encoding='utf-8') as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith('#'):
                continue
            parts = line.split('\t')
            if len(parts) >= 2:
                base[parts[0]] = float(parts[1])
    cur = {r['module']: r['line_pct'] for r in rows}
    dropped, improved, missing, added = [], [], [], []
    for m, b in base.items():
        if m not in cur:
            missing.append(m)
        elif cur[m] + 1e-9 < b - tolerance:
            dropped.append((m, b, cur[m]))
        elif cur[m] > b + tolerance:
            improved.append((m, b, cur[m]))
    for m in cur:
        if m not in base:
            added.append(m)

    print('\n' + '=' * 62)
    print(f'模块级基线比对（容差 {tolerance} 点，基线 {os.path.relpath(baseline_path, root)}）')
    print('=' * 62)
    for m, b, c in sorted(dropped, key=lambda x: x[2] - x[1]):
        print(f'  DROP  {m:<38} {b:6.2f}% → {c:6.2f}%  ({c - b:+.2f})')
    for m, b, c in sorted(improved, key=lambda x: x[1] - x[2]):
        print(f'  UP    {m:<38} {b:6.2f}% → {c:6.2f}%  ({c - b:+.2f})')
    if missing:
        print(f'  N/A   {len(missing)} 个模块本次没有报告（只跑了部分模块？）：{", ".join(sorted(missing)[:5])}'
              + (' ...' if len(missing) > 5 else ''))
    if added:
        print(f'  NEW   {len(added)} 个模块不在基线里：{", ".join(sorted(added)[:5])}'
              + (' ...' if len(added) > 5 else '') + '，确认后跑 --write-baseline')
    print(f'  基线 {len(base)} 个，本次 {len(cur)} 个；跌破 {len(dropped)}，提升 {len(improved)}')

    if dropped:
        print(f'\n✗ {len(dropped)} 个模块覆盖率跌破基线 {tolerance} 点以上', file=sys.stderr)
        sys.exit(1)
    if improved:
        print(f'\n✓ 无回退；{len(improved)} 个模块有提升，可择机 --write-baseline 抬高棘轮')
    else:
        print('\n✓ 无模块跌破基线')
PY