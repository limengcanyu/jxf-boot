#!/usr/bin/env bash
# 只跑集成测试（*IT）：改完 @Component 的构造器/装配、SQL/DDL、配置绑定之后的那一步。
#
# 为什么单独有这个脚本：
#   单测口径（-Dtest='!*IT'）覆盖不到"Spring 能不能把这个 bean 装配起来"。
#   4.6.288 就是例子：给 JavaSourceRunner 加了个测试用的双构造器，118 条单测全绿、
#   PIT 98.7% 照旧 PASS，但容器里报 No default constructor found，ExecuteEndpointIT
#   的 14 条全部 ERROR。**单测绿 ≠ 上下文起得来**，而跑一次 IT 只要能记住就够了——
#   手工拼成 mvn -pl x -Pintegration verify 太长，于是没人跑。
#
# 与 healthcheck.sh / check-it-not-skipped.sh 的分工：
#   healthcheck.sh <模块> --with-it   13 项静态检查 + 单测 + 覆盖率 + IT，做体检时用
#   check-it-not-skipped.sh          CI/release 的闸门：扫全仓现存 failsafe 报告，"跳过即失败"
#   本脚本                            只跑指定模块的 IT，改完一处随手验，几十秒到几分钟
# 三者的判据一致（跳过不等于通过），只是时机不同：日常随手验 / 体检 / 发版闸门。
#
# 用法：
#   ./scripts/it-check.sh asura-batch            # 跑一个模块的 IT
#   ./scripts/it-check.sh asura-batch asura-jwt  # 跑多个
#   MAVEN_OFFLINE= ./scripts/it-check.sh asura-batch   # 在线解析依赖（空 ~/.m2 时用）
#
# 退出码：0 全绿；1 有 IT 失败/被跳过；2 用法或环境问题（Docker 不可用等）。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

MVN="${MVN:-mvn}"
if ! command -v "$MVN" >/dev/null 2>&1; then
    export PATH="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin:$PATH"
    command -v "$MVN" >/dev/null 2>&1 || { echo "找不到 mvn，先 export PATH 指到 Maven 目录" >&2; exit 2; }
fi

MODULES=()
for arg in "$@"; do
    case "$arg" in
        -h|--help) sed -n '2,26p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
        -*) echo "未知参数：${arg}（--help 看用法）" >&2; exit 2 ;;
        *) MODULES+=("$arg") ;;
    esac
done

if [ ${#MODULES[@]} -eq 0 ]; then
    echo "用法：./scripts/it-check.sh <模块>...   （--help 看全部说明）" >&2
    exit 2
fi

for mod in "${MODULES[@]}"; do
    [ -d "$mod" ] || { echo "✗ ${mod}：没有这个目录" >&2; exit 2; }
done

# IT 会起 Testcontainers 容器。Docker 不可用时 @Testcontainers(disabledWithoutDocker = true)
# 的基类会把整个类**跳过**，构建照样 BUILD SUCCESS——"全绿但其实一条没跑"是最坏的假绿。
# 所以这里先硬性检查，宁可提前退 2 也不让它静默跳过。
if ! docker info >/dev/null 2>&1; then
    echo "✗ Docker 不可用：IT 依赖 Testcontainers 起真实库/中间件。" >&2
    echo "  不跑 IT 等于没验（基类会把用例静默跳过），先启动 Docker Desktop 再重试。" >&2
    exit 2
fi

# 容器内的服务要能回连宿主：Testcontainers 默认取 docker0 地址，本机跑测试统一钉到回环。
export TESTCONTAINERS_HOST_OVERRIDE="${TESTCONTAINERS_HOST_OVERRIDE:-127.0.0.1}"

# 本地默认离线（依赖都在 ~/.m2，省掉每次查远端）；空仓库里显式清空这个变量。
MAVEN_OFFLINE="${MAVEN_OFFLINE--o}"

MODLIST=$(IFS=,; echo "${MODULES[*]}")

echo "模块：${MODLIST}　Docker：可用　TESTCONTAINERS_HOST_OVERRIDE=${TESTCONTAINERS_HOST_OVERRIDE}"
echo

# 只跑 IT：直接调 failsafe 的 integration-test + verify。
# 不走 verify 生命周期，是为了不把该模块的单测再跑一遍（那部分每天在跑，这里要的是快）。
LOG="/tmp/it-check.log"
if ! "$MVN" -B -ntp $MAVEN_OFFLINE -pl "$MODLIST" -Pintegration \
        test-compile failsafe:integration-test failsafe:verify > "$LOG" 2>&1; then
    echo "✗ 集成测试失败，日志：${LOG}"
    grep -E "Tests run:.*(Failures: [1-9]|Errors: [1-9])|<<< (FAILURE|ERROR)" "$LOG" | tail -20
    echo
    echo "定位：grep -nE 'Tests run|ERROR' ${LOG}"
    # 容器起不来有一类特别容易被误判成"MySQL/测试代码有问题"的原因：Docker 虚拟机磁盘满。
    # 症状是容器日志里 `posix_fallocate ... error 28` / `No space left on device` /
    # `The table 'time_zone_transition' is full`，而外层只看到"启动超时"。
    if grep -qE "No space left on device|error number 28|posix_fallocate" "$LOG"; then
        echo
        echo "⚠ 这是 Docker 虚拟机磁盘满了，不是代码问题。先腾地方再重跑："
        echo "  docker volume ls -qf dangling=true | xargs -r docker volume rm   # 孤儿匿名卷（本次实测腾出 20.8G）"
        echo "  docker builder prune -f; docker image prune -f                   # 构建缓存与悬空镜像"
        echo "  看不到余量时确认：docker run --rm alpine:3.20 df -h /"
    fi
    exit 1
fi

# 汇总：把每个模块的 IT 条数、失败、跳过都摆出来。
# 跳过数必须为 0 —— 它只可能来自"容器没起来/被 disabled"，那等于这条 IT 没跑。
echo "================ 结论 ================"
TOTAL=0
SKIPPED=0
FAILED=0
for mod in "${MODULES[@]}"; do
    DIR="${mod}/target/failsafe-reports"
    if [ ! -d "$DIR" ]; then
        printf '%-28s %s\n' "$mod" "没有 IT（target/failsafe-reports 不存在）"
        continue
    fi
    read -r RUN SKIP FAIL ERR <<<"$(python3 - "$DIR" <<'PY'
import glob, os, re, sys
run = skip = fail = err = 0
for path in glob.glob(os.path.join(sys.argv[1], '*.txt')):
    text = open(path, encoding='utf-8', errors='replace').read()
    m = re.search(r'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)', text)
    if m:
        run += int(m.group(1)); fail += int(m.group(2))
        err += int(m.group(3)); skip += int(m.group(4))
print(run, skip, fail, err)
PY
)"
    TOTAL=$(( TOTAL + ${RUN:-0} ))
    SKIPPED=$(( SKIPPED + ${SKIP:-0} ))
    FAILED=$(( FAILED + ${FAIL:-0} + ${ERR:-0} ))
    printf '%-28s %s 条，失败 %s，错误 %s，跳过 %s\n' "$mod" "${RUN:-0}" "${FAIL:-0}" "${ERR:-0}" "${SKIP:-0}"
done
echo

# 清理测试容器：只按 label 过滤，绝不碰 asura-mysql / yc-* / yichen-* 这些自己的容器。
# 中途 Ctrl-C 会留下孤儿容器占内存，导致下一轮容器起不来——这也是收尾必须做的一步。
CLEANED=$(docker ps -aq --filter "label=org.testcontainers=true" 2>/dev/null | wc -l | tr -d ' ')
if [ "${CLEANED:-0}" -gt 0 ]; then
    docker rm -fv $(docker ps -aq --filter "label=org.testcontainers=true") >/dev/null 2>&1
    echo "已清理 ${CLEANED} 个测试容器（label=org.testcontainers=true）"
fi

if [ "${FAILED:-0}" -gt 0 ]; then
    echo "✗ ${FAILED} 条失败/错误"
    exit 1
fi
if [ "${SKIPPED:-0}" -gt 0 ]; then
    echo "✗ ${SKIPPED} 条被跳过：IT 被跳过只可能是容器没起来（Docker 中途挂了？），"
    echo "  这种情况构建是绿的，但那条断言根本没执行过。"
    exit 1
fi
if [ "${TOTAL:-0}" -eq 0 ]; then
    echo "⚠ 没跑任何 IT：确认模块里是否有 *IT.java（failsafe 只认这个后缀）"
    exit 1
fi
echo "✓ ${TOTAL} 条 IT 全绿"