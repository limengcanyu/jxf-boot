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
PY