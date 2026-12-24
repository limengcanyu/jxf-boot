#!/usr/bin/env bash
# 体检：集成测试有没有"没跑却说通过"。
#
# 为什么单独成一项：`AbstractXxxIntegrationTest` 上的
# `@Testcontainers(disabledWithoutDocker = true)` 是**对的**——没装 Docker 的人不该连编译都过不去。
# 但它的副作用是"整类测试被跳过，BUILD 依然是 SUCCESS"。这类失败在 CI 上的表现是：
# 一条 IT 都没跑，全绿，然后带着一个坏版本发出去。
#
# 判两件事：
#   1. 报告数为 0 → 失败。failsafe 根本没执行（忘了 `-Pintegration`、或 `-DskipITs` 忘了关）。
#   2. skipped 合计 > 0 → 失败。有 IT 被跳过，跳过不等于通过。
#
# 用法：
#   ./scripts/check-it-not-skipped.sh              # 统计现存的 failsafe 报告
#   ./scripts/check-it-not-skipped.sh --clean      # 先删掉全部 target/failsafe-reports 再统计
#                                                 # （release-check 用这个：旧报告不能代表本轮）
#   ./scripts/check-it-not-skipped.sh --strict     # 有问题返回 1（默认就是 1，留作显式声明）
#
# 退出码：0 全部跑过；1 有跳过或没有报告；2 参数错误。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

CLEAN=0
for arg in "$@"; do
  case "$arg" in
    --clean) CLEAN=1 ;;
    --strict) : ;;
    -h|--help) sed -n '2,22p' "$0"; exit 0 ;;
    *) echo "未知参数：${arg}（--help 看用法）" >&2; exit 2 ;;
  esac
done

if [[ $CLEAN -eq 1 ]]; then
  REMOVED="$(find . -type d -path '*/target/failsafe-reports' -prune -print 2>/dev/null | wc -l | tr -d ' ')"
  find . -type d -path '*/target/failsafe-reports' -prune -exec rm -rf {} + 2>/dev/null
  echo "已清掉 $REMOVED 个旧的 failsafe 报告目录（旧报告不能代表本轮）"
fi

REPORT="$(python3 - <<'PY'
import glob
import re
import sys

files = 0
total = skipped = failures = errors = 0
per_module_skipped = []

for path in glob.glob('*/target/failsafe-reports/TEST-*.xml'):
    with open(path, encoding='utf-8', errors='ignore') as f:
        head = f.read(4000)
    t = re.search(r'tests="(\d+)"', head)
    if not t:
        continue
    files += 1
    total += int(t.group(1))
    k = re.search(r'skipped="(\d+)"', head)
    skipped += int(k.group(1)) if k else 0
    fa = re.search(r'failures="(\d+)"', head)
    failures += int(fa.group(1)) if fa else 0
    er = re.search(r'errors="(\d+)"', head)
    errors += int(er.group(1)) if er else 0
    if k and int(k.group(1)) > 0:
        per_module_skipped.append((path.split('/')[0], int(k.group(1))))

print(f'{files}\t{total}\t{skipped}\t{failures}\t{errors}')
for module, n in sorted(per_module_skipped):
    print(f'  SKIP  {module:<40} {n} 条')
PY
)"

SUMMARY="$(echo "$REPORT" | head -1)"
FILES="$(echo "$SUMMARY" | cut -f1)"
TOTAL="$(echo "$SUMMARY" | cut -f2)"
SKIPPED="$(echo "$SUMMARY" | cut -f3)"
FAILURES="$(echo "$SUMMARY" | cut -f4)"
ERRORS="$(echo "$SUMMARY" | cut -f5)"

echo "$REPORT" | tail -n +2

if [[ "$FILES" -eq 0 ]]; then
  echo "✗ 一条 failsafe 报告都没有：集成测试根本没执行" >&2
  echo "  常见原因：忘了 -Pintegration；或用了 -DskipITs=true；或 -Dtest='*IT' 让 surefire 代跑了" >&2
  exit 1
fi

if [[ "$SKIPPED" -gt 0 ]]; then
  echo "✗ 集成测试被跳过 $SKIPPED / $TOTAL 条（$FILES 个报告）：跳过不等于通过" >&2
  echo "  常见原因：Docker 不可用；镜像没缓存；容器内存不足起不来" >&2
  exit 1
fi

if [[ "$FAILURES" -gt 0 || "$ERRORS" -gt 0 ]]; then
  echo "✗ 报告里有失败/错误：failures=${FAILURES} errors=${ERRORS}（Maven 应该已经红了，这里再兜一次）" >&2
  exit 1
fi

echo "✓ 集成测试 $TOTAL 条全部执行，skipped 0（$FILES 个报告）"