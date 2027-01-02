#!/usr/bin/env bash
# 发版前的一键回归：把"对外承诺的这一版"该跑的测试一次跑完。
#
# 为什么需要它：1.6.5 发版时只跑了 `mvn install -DskipTests`——全仓 5719 条单测、
# 15 个模块的集成测试、23 项静态体检，一条都没跑，tag 就打出去了。发版是整个流程里
# 唯一一次"对外承诺质量"的动作，反而是回归最弱的一步。
#
# 它做的事（顺序固定，前面失败后面照跑，最后一次性给结论）：
#   1. 脚本自检：scripts/*.sh 语法 + 裸变量紧贴非 ASCII（4.6.235 踩过）
#   2. 全仓 install + 覆盖率：完整模式带 -Pintegration（单测 + 集成测试 + 打包），
#      --skip-it 只跑单测（报告因此是"仅单测"口径，正好和覆盖率基线同口径）
#   3. 集成测试跳过数必须为 0：`@Testcontainers(disabledWithoutDocker = true)`
#      在无 Docker 时让测试**跳过**而不是失败，汇总行里的 skipped 很容易被忽略
#   4. 覆盖率门槛：全局 ≥75%（与 CI 同一门槛）+ 71 个模块逐个不跌破
#      scripts/coverage-baseline.txt 的基线（--skip-it 也跑这条，口径均为仅单测）
#   5. 全仓体检 23 项（--with-deps 时再加依赖巡检，需要联网，约 20 秒）
#   6. 启动冒烟：baseline 里 41 个模块逐个 java -jar，验"打出来的包起不起得来"
#      （--skip-it 也跑，因为 install 已经产出 jar；约 4 分钟）
#   7. 变异测试（仅 --with-mutation）：白名单 67 个模块断言强度不跌破基线（约 30 分钟）
#   8. 清理 Testcontainers 容器（只清 label=org.testcontainers=true）
#
# 用法：
#   ./scripts/release-check.sh              # 完整回归（要 Docker，1.6.9 实测 125 分钟）
#   ./scripts/release-check.sh --skip-it    # 只跑单测 + 体检 + 冒烟（无 Docker 时用，1.6.9 实测 18 分钟）
#   ./scripts/release-check.sh --with-deps  # 再加依赖最新版巡检（联网，约 20 秒）
#   ./scripts/release-check.sh --with-mutation  # 再加变异测试（约 30 分钟，抓"断言被写弱"）
#   ./scripts/release-check.sh --offline    # 强制离线（依赖都已在本地仓库时更快）
#   ./scripts/release-check.sh --yes        # 完整模式不再问"这次是不是发版"（自动化用）
#
# 完整模式（约 2 小时）要显式点头：--yes，或交互式输入 yes，或 RELEASE_CHECK_FORCE=1。
# 只改一个模块别跑这一档，跑 TESTING.md 第 6.5 节的单模块四道闸；只想快查加 --skip-it。
#
# 退出码：0 全部通过；1 有步骤失败（表格里会点名是哪一个）；2 用法错误或没确认。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

SKIP_IT=0
WITH_DEPS=0
WITH_MUTATION=0
OFFLINE=0
CONFIRM_FULL=0
for arg in "$@"; do
  case "$arg" in
    --skip-it) SKIP_IT=1 ;;
    --with-deps) WITH_DEPS=1 ;;
    --with-mutation) WITH_MUTATION=1 ;;
    --offline) OFFLINE=1 ;;
    --yes|-y) CONFIRM_FULL=1 ;;
    -h|--help) sed -n '2,33p' "$0"; exit 0 ;;
    *) echo "未知参数：${arg}（--help 看用法）" >&2; exit 2 ;;
  esac
done

# 完整模式（约 2 小时）只在"这次要对外承诺"时才值得跑。
# 1.6.8 那天为求心里踏实整跑了三次：104 分 + 41 分 + 82 分，其中前两轮是被偶发/工具误判打回的，
# 而当天 80% 的改动只涉及一个模块。所以给完整档加一道确认：不是发版就退回去跑单模块闸门。
if [[ $SKIP_IT -eq 0 && ${RELEASE_CHECK_FORCE:-0} != 1 && $CONFIRM_FULL -eq 0 ]]; then
  echo "完整模式约 2 小时（全仓 install + 集成测试 + 覆盖率 + 体检 + 启动冒烟）。"
  echo "  只改了一个模块      → 跑 TESTING.md 第 6.5 节的单模块四道闸，2~12 分钟，别在这里等 2 小时"
  echo "  只想快查编译/单测/覆盖率 → ./scripts/release-check.sh --skip-it（约 18 分钟）"
  if [[ -t 0 ]]; then
    printf '确认这次是发版 / 改发版脚本 / 大版本升级 / 对外交付，输入 yes 继续：'
    read -r ANSWER
    if [[ "$ANSWER" != "yes" ]]; then
      echo "已取消（没有开始构建）。"
      exit 2
    fi
  else
    echo "非交互环境需要显式确认：加 --yes，或设 RELEASE_CHECK_FORCE=1。" >&2
    exit 2
  fi
fi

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
# 4.6.339：原来这里无条件 `record PASS`，mvn 不可用 / 读不到版本时表格里仍是"PASS Java 未知"，
# 第 0 步"环境"这一行永远是绿的。闸门的第一项检查形同虚设——第 2 步会炸，但表格不会指向环境。
if [[ -n "$JAVA_VER" ]]; then
  record PASS "Java" "$JAVA_VER"
else
  record FAIL "Java" "读不到 Java 版本（mvn 不可用？先跑 mvn -v）"
fi
if [[ $SKIP_IT -eq 0 ]]; then
  if docker info >/dev/null 2>&1; then
    record PASS "Docker" "可用（集成测试要起容器）"
  else
    record FAIL "Docker" "不可用：装不了容器就跑不了集成测试，换 --skip-it"
  fi
else
  record SKIP "Docker" "--skip-it，不需要容器"
fi

step "1. 脚本自检（scripts/ 能不能活下来）"
# 4.6.235 的教训：`$VAR（`这种写法在 set -u 下会把全角括号吃进变量名，脚本自己炸掉，
# 而炸在中间步骤时退出码仍是 0——关卡脚本"什么都没查却说通过"比不查更坏。
if bash scripts/check-script-safety.sh --strict > /tmp/release-check-script-safety.log 2>&1; then
  record PASS "脚本自检" "$(grep -Eo '[0-9]+ 个脚本' /tmp/release-check-script-safety.log | head -1)"
else
  record FAIL "脚本自检" "见 /tmp/release-check-script-safety.log"
fi

step "2. 全仓 install + 覆盖率（完整模式含集成测试，--skip-it 只跑单测）"
# 完整模式下先把上一轮的 IT 报告全清掉：本地 build 不 clean，留着旧报告时，
# 本轮"某模块根本没跑 IT"和"跑了且全过"在报告里长得一模一样。
if [[ $SKIP_IT -eq 0 ]]; then
  OLD_REPORTS="$(find . -type d -path '*/target/failsafe-reports' -prune 2>/dev/null | wc -l | tr -d ' ')"
  find . -type d -path '*/target/failsafe-reports' -prune -exec rm -rf {} + 2>/dev/null
  echo "  已清掉 $OLD_REPORTS 个旧 failsafe 报告目录（只统计本轮生成的）"
fi
LOG=/tmp/release-check-build.log
# -Pcoverage 两种模式都开：基线是"仅单测"口径，--skip-it 正好产出同口径报告，
# 于是没有 Docker 的机器也能查到模块级覆盖率回退（这是平时最常跑的一条路）。
MVN_ARGS=(-B -ntp -fae install -Pcoverage)
if [[ $SKIP_IT -eq 0 ]]; then
  MVN_ARGS+=(-Pintegration)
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
  # 容器起不来最容易被误判的一类：Docker 虚拟机磁盘满（容器日志里是 error 28）。
  if grep -qE "No space left on device|error number 28|posix_fallocate" "$LOG"; then
    echo "  ⚠ 判定：Docker 虚拟机磁盘满，不是测试或代码问题。腾地方后重跑："
    echo "    docker volume ls -qf dangling=true | xargs -r docker volume rm"
    echo "    docker builder prune -f; docker image prune -f"
  fi
fi

if [[ $SKIP_IT -eq 1 ]]; then
  record SKIP "集成测试跳过数" "--skip-it，留到发版时查"
else
  step "3. 集成测试有没有「没跑却说通过」"
  # 判定逻辑单独成脚本：CI 与本地必须用同一份，否则两处实现早晚漂移。
  # 它查三件事：报告数 0（failsafe 没执行）、skipped > 0、报告里还有 failures/errors。
  IT_LOG=/tmp/release-check-it.log
  if bash scripts/check-it-not-skipped.sh > "$IT_LOG" 2>&1; then
    record PASS "集成测试跳过" "$(grep -Eo '集成测试 [0-9]+ 条全部执行' "$IT_LOG" | head -1)"
  else
    IT_WHY="$(grep -E '^✗' "$IT_LOG" | head -1 | cut -c1-90)"
    record FAIL "集成测试跳过" "${IT_WHY:-见 $IT_LOG}"
  fi
fi

# 覆盖率放在 IT 判断之外：--skip-it 时报告是"仅单测"口径，与基线文件完全同口径，查得最准；
# 完整模式报告是"单测 + IT"口径，数字只会更高，比对不会误报下跌。
step "4. 覆盖率门槛（全局 75% + 模块级基线）"
COV_SCOPE="单测+集成测试"
[[ $SKIP_IT -eq 1 ]] && COV_SCOPE="仅单测"
echo "  口径：${COV_SCOPE}（基线文件按仅单测口径记录）"
COV_LOG=/tmp/release-check-coverage.log
if bash scripts/coverage-summary.sh --fail-under 75 > "$COV_LOG" 2>&1; then
  LINE="$(grep -Eo '全局行覆盖率 [0-9.]+%' "$COV_LOG" | tail -1)"
  record PASS "覆盖率 ≥75%" "${LINE:-见 $COV_LOG}"
else
  record FAIL "覆盖率 <75%" "见 ${COV_LOG}（按模块排的明细在里面）"
fi

# 全局 75% 挡不住"某个模块从 98 掉到 80"：全局还很高，退化被稀释。基线按模块记数字。
BASE_LOG=/tmp/release-check-baseline.log
if [[ ! -f scripts/coverage-baseline.txt ]]; then
  record SKIP "模块级基线" "基线文件不存在，先跑 coverage-summary.sh --reset-baseline"
elif bash scripts/coverage-summary.sh --check-baseline > "$BASE_LOG" 2>&1; then
  BASE_LINE="$(grep -Eo '跌破 [0-9]+' "$BASE_LOG" | tail -1)"
  record PASS "模块级基线" "无回退（${BASE_LINE:-见 $BASE_LOG}）"
else
  DROP_LINE="$(grep -E '^  DROP' "$BASE_LOG" | head -3 | sed 's/^  DROP  //' | tr '\n' ';' | cut -c1-90)"
  record FAIL "模块级基线" "${DROP_LINE:-见 $BASE_LOG}"
fi

step "5. 全仓体检"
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

step "6. 启动冒烟（java -jar 到底起不起得来）"
# 单测与 IT 跑的是 test classpath；repackage、Main-Class、嵌套 jar、打进 jar 的 yml
# 只有 `java -jar` 才走到。--skip-it 也跑：install 已经产出 jar，成本约 4 分钟。
SMOKE_LOG=/tmp/release-check-smoke.log
if [[ ! -f scripts/smoke-baseline.txt ]]; then
  record SKIP "启动冒烟" "缺 scripts/smoke-baseline.txt"
elif bash "$ROOT/scripts/smoke-start.sh" > "$SMOKE_LOG" 2>&1; then
  SMOKE_LINE="$(grep -Eo '[0-9]+ 个模块全部起得来' "$SMOKE_LOG" | tail -1)"
  record PASS "启动冒烟" "${SMOKE_LINE:-见 $SMOKE_LOG}"
else
  SMOKE_WHY="$(grep -E '^PASS [0-9]+ / FAIL' "$SMOKE_LOG" | tail -1 | cut -c1-90)"
  record FAIL "启动冒烟" "${SMOKE_WHY:-见 $SMOKE_LOG}"
  echo "  日志：${SMOKE_LOG}（单个模块的完整日志在 /tmp/asura-smoke-<模块>.log）"
fi

if [[ $WITH_MUTATION -eq 1 ]]; then
  step "7. 变异测试（断言强度，不是覆盖率）"
  MUT_LOG=/tmp/release-check-mutation.log
  if bash scripts/mutation-check.sh --all > "$MUT_LOG" 2>&1; then
    MUT_LINE="$(grep -E '^  asura-' "$MUT_LOG" | awk '{print $1" "$2}' | tr '\n' ' ' | cut -c1-90)"
    record PASS "变异测试" "${MUT_LINE:-见 $MUT_LOG}"
  else
    SURV_LINE="$(grep -E '存活 [1-9]' "$MUT_LOG" | head -3 | tr -s ' ' | tr '\n' ';' | cut -c1-90)"
    record FAIL "变异测试" "${SURV_LINE:-见 $MUT_LOG}"
    echo "  日志：$MUT_LOG"
  fi
fi

step "8. 清理测试容器与孤儿匿名卷"
# 固定步骤：只清 Testcontainers 的容器（带 -v）与无人引用的匿名卷，
# 绝不碰 asura-mysql / yc-* / yichen-* 等业务容器，也不碰具名卷。
CLEAN_LOG="$(mktemp -t clean-tc.XXXXXX)"
if bash "$ROOT/scripts/clean-testcontainers.sh" | tee "$CLEAN_LOG"; then
  record PASS "清理容器" "$(grep -E '已清|干净' "$CLEAN_LOG" | tail -1)"
else
  record FAIL "清理容器" "见输出"
fi
rm -f "$CLEAN_LOG"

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