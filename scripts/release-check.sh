#!/usr/bin/env bash
# 发版前的一键回归：把"对外承诺的这一版"该跑的测试一次跑完。
#
# 为什么需要它：1.6.5 发版时只跑了 `mvn install -DskipTests`——全仓 5719 条单测、
# 15 个模块的集成测试、16 项静态体检，一条都没跑，tag 就打出去了。发版是整个流程里
# 唯一一次"对外承诺质量"的动作，反而是回归最弱的一步。
#
# 它做的事（顺序固定，前面失败后面照跑，最后一次性给结论）：
#   1. 全仓 install，带 -Pintegration 与 -Pcoverage：单测 + 集成测试 + 打包 + 覆盖率
#   2. 集成测试跳过数必须为 0：`@Testcontainers(disabledWithoutDocker = true)`
#      在无 Docker 时让测试**跳过**而不是失败，汇总行里的 skipped 很容易被忽略
#   3. 覆盖率门槛（scripts/coverage-summary.sh --fail-under 75，与 CI 同一门槛）
#   4. 全仓体检 13 项（--with-deps 时再加依赖巡检，需要联网）
#   5. 清理 Testcontainers 容器（只清 label=org.testcontainers=true）
#
# 用法：
#   ./scripts/release-check.sh              # 完整回归（要 Docker，约 60-90 分钟）
#   ./scripts/release-check.sh --skip-it    # 只跑单测 + 体检（无 Docker 时用）
#   ./scripts/release-check.sh --with-deps  # 再加依赖最新版巡检（联网，约 40 秒）
#   ./scripts/release-check.sh --offline    # 强制离线（依赖都已在本地仓库时更快）
#
# 退出码：0 全部通过；1 有步骤失败（表格里会点名是哪一个）。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

SKIP_IT=0
WITH_DEPS=0
OFFLINE=0
for arg in "$@"; do
  case "$arg" in
    --skip-it) SKIP_IT=1 ;;
    --with-deps) WITH_DEPS=1 ;;
    --offline) OFFLINE=1 ;;
    -h|--help) sed -n '2,28p' "$0"; exit 0 ;;
    *) echo "未知参数：$arg（--help 看用法）" >&2; exit 2 ;;
  esac
done

MVN="mvn"
if [[ ! -x "$(command -v mvn 2>/dev/null)" ]]; then
  # 仓库惯例：Maven 来自 IDEA 自带的那份
  IDEA_MVN="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin/mvn"
  [[ -x "$IDEA_MVN" ]] && MVN="$IDEA_MVN"
fi

# macOS + Docker Desktop 上 localhost 先解析成 ::1，端口只发布在 127.0.0.1，
# Testcontainers 的端口等待会一律 Connection refused（TESTING.md 第 5 节）。
if [[ "$(uname -s)" == "Darwin" ]]; then
  export TESTCONTAINERS_HOST_OVERRIDE="${TESTCONTAINERS_HOST_OVERRIDE:-127.0.0.1}"
fi

RESULTS=()
FAILED=0
NOTE=()

record() { # record PASS|FAIL|SKIP 名称 备注
  RESULTS+=("$1|$2|$3")
  [[ "$1" == "FAIL" ]] && FAILED=1
  printf '  %-6s %-28s %s\n' "$1" "$2" "$3"
}

step() {
  echo
  echo "--------------------------------------------------------------"
  echo "$1"
  echo "--------------------------------------------------------------"
}

START=$(date +%s)

step "0. 环境"
JAVA_VER="$("$MVN" -v 2>/dev/null | awk -F'[ ,]' '/Java version/{print $3; exit}')"
record PASS "Java" "${JAVA_VER:-未知}"
if [[ $SKIP_IT -eq 0 ]]; then
  if docker info >/dev/null 2>&1; then
    record PASS "Docker" "可用（集成测试要起容器）"
  else
    record FAIL "Docker" "不可用：装不了容器就跑不了集成测试，换 --skip-it"
  fi
else
  record SKIP "Docker" "--skip-it，不需要容器"
fi

step "1. 全仓 install（单测 + 集成测试 + 打包 + 覆盖率）"
LOG=/tmp/release-check-build.log
MVN_ARGS=(-B -ntp -fae install)
if [[ $SKIP_IT -eq 0 ]]; then
  MVN_ARGS+=(-Pintegration -Pcoverage)
fi
[[ $OFFLINE -eq 1 ]] && MVN_ARGS+=(-o)
BUILD_START=$(date +%s)
if "$MVN" "${MVN_ARGS[@]}" > "$LOG" 2>&1; then
  ELAPSED=$(( $(date +%s) - BUILD_START ))
  record PASS "构建与测试" "$((ELAPSED / 60)) 分 $((ELAPSED % 60)) 秒"
else
  BRIEF="$(grep -E '<<< (FAILURE|ERROR)|BUILD FAILURE' "$LOG" | head -2 | tr '\n' ' ' | cut -c1-100)"
  record FAIL "构建与测试" "${BRIEF:-见 $LOG}"
  echo "  日志：$LOG"
fi

if [[ $SKIP_IT -eq 1 ]]; then
  record SKIP "集成测试跳过数" "--skip-it，留到发版时查"
  record SKIP "覆盖率 ≥75%" "--skip-it，未生成 jacoco 报告"
else
  step "2. 集成测试跳过数必须为 0"
  # 无 Docker 时基类会跳过整个测试类，BUILD 仍然是 SUCCESS。汇总行进不了报告，
  # 所以逐个读 failsafe 报告里的 skipped 属性。
  SKIP_INFO="$(python3 - <<'PY'
import glob, re
total = skipped = files = 0
for f in glob.glob('*/target/failsafe-reports/TEST-*.xml'):
    s = open(f, encoding='utf-8', errors='ignore').read(4000)
    t = re.search(r'tests="(\d+)"', s)
    k = re.search(r'skipped="(\d+)"', s)
    if t:
        files += 1
        total += int(t.group(1))
        skipped += int(k.group(1)) if k else 0
print(f'{files}\t{total}\t{skipped}')
PY
)"
  IT_FILES="${SKIP_INFO%%$'\t'*}"
  REST="${SKIP_INFO#*$'\t'}"
  IT_TOTAL="${REST%%$'\t'*}"
  IT_SKIPPED="${REST#*$'\t'}"
  if [[ "$IT_FILES" -eq 0 ]]; then
    record FAIL "集成测试报告" "一条报告都没有：failsafe 没执行（忘了 -Pintegration？）"
  elif [[ "$IT_SKIPPED" -gt 0 ]]; then
    record FAIL "集成测试跳过" "跳过 $IT_SKIPPED / $IT_TOTAL 条：Docker 或镜像有问题，跳过不等于通过"
  else
    record PASS "集成测试跳过" "0 条（共 $IT_TOTAL 条，$IT_FILES 个报告）"
  fi

  step "3. 覆盖率门槛"
  COV_LOG=/tmp/release-check-coverage.log
  if bash scripts/coverage-summary.sh --fail-under 75 > "$COV_LOG" 2>&1; then
    LINE="$(grep -Eo '全局行覆盖率 [0-9.]+%' "$COV_LOG" | tail -1)"
    record PASS "覆盖率 ≥75%" "${LINE:-见 $COV_LOG}"
  else
    record FAIL "覆盖率 <75%" "见 $COV_LOG（按模块排的明细在里面）"
  fi
fi

step "4. 全仓体检"
HC_LOG=/tmp/release-check-healthcheck.log
if [[ $WITH_DEPS -eq 1 ]]; then
  bash scripts/healthcheck.sh --all --with-deps > "$HC_LOG" 2>&1
else
  bash scripts/healthcheck.sh --all > "$HC_LOG" 2>&1
fi
HC_LINE="$(grep -Eo 'PASS [0-9]+ / FAIL [0-9]+' "$HC_LOG" | tail -1)"
if grep -q 'FAIL 0' <<< "$HC_LINE"; then
  record PASS "体检" "$HC_LINE"
else
  record FAIL "体检" "${HC_LINE:-见 $HC_LOG}"
  echo "  日志：$HC_LOG"
fi

step "5. 清理测试容器"
# 固定步骤：只清 Testcontainers 的，绝不碰 asura-mysql / yc-* / yichen-* 等业务容器。
LEFT="$(docker ps -aq --filter "label=org.testcontainers=true" 2>/dev/null | wc -l | tr -d ' ')"
if [[ "$LEFT" -gt 0 ]]; then
  docker rm -f $(docker ps -aq --filter "label=org.testcontainers=true") >/dev/null 2>&1
  sleep 1
  LEFT="$(docker ps -aq --filter "label=org.testcontainers=true" 2>/dev/null | wc -l | tr -d ' ')"
  record PASS "清理容器" "已清理，残留 $LEFT"
else
  record PASS "清理容器" "无需清理"
fi

TOTAL_ELAPSED=$(( $(date +%s) - START ))
echo
echo "=============================================================="
echo "  结果   步骤                          备注"
echo "--------------------------------------------------------------"
for row in "${RESULTS[@]}"; do
  IFS='|' read -r state name note <<< "$row"
  printf '  %-6s %-28s %s\n' "$state" "$name" "$note"
done
echo "--------------------------------------------------------------"
if [[ $FAILED -eq 0 ]]; then
  echo "发版前回归通过（$((TOTAL_ELAPSED / 60)) 分 $((TOTAL_ELAPSED % 60)) 秒）。"
  echo "把这行结论贴进发版 commit message，别只写版本号。"
else
  echo "有步骤失败（$((TOTAL_ELAPSED / 60)) 分 $((TOTAL_ELAPSED % 60)) 秒）。修完重跑，不要带着红灯发版。"
fi
echo "=============================================================="
exit $FAILED