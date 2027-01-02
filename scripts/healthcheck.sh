#!/usr/bin/env bash
# 一体化体检入口。把散落的检查脚本收成一个命令，一个模块一次跑完并给出 PASS/FAIL 摘要。
#
# 为什么要有这个脚本：
#   之前每轮都是手工拼 9 条 bash + 2 条 mvn，漏一条就不会发现（4.6.190 的
#   HttpClient 泄漏就是这么漏掉的——没有任何一条命令会去查它）。
#   流程不脚本化，质量就取决于"这一轮有没有想起来"。
#
# 两种模式：
#   全仓（默认 / --all）：只跑 16 项静态检查，纯文本扫描，秒级，不起任何容器
#                        加 --with-deps 才跑第 17 项「依赖最新版」（唯一联网的检查）
#   单模块：16 项里能限定到模块的就限定，剩下 6 项是全仓脚本（BOM/空壳/4xx/
#          异常出口/信封/文案），照跑但标注"[全仓项]"，并额外跑单测与覆盖率
#
# 资源约束（用户明确要求）：
#   单模块跑测试时先清掉该模块的旧报告，保证数字可信；
#   --with-it 才会起容器，且结束后立即清理 label=org.testcontainers=true，
#   绝不碰 asura-mysql / asura-consul-probe / yichen-* / yc-* 这些用户自己的容器。
#
# 用法：
#   ./scripts/healthcheck.sh                          # 全仓 16 项
#   ./scripts/healthcheck.sh --all                    # 同上
#   ./scripts/healthcheck.sh --all --with-deps         # 再加依赖版本巡检（联网）
#   ./scripts/healthcheck.sh asura-kafka              # 该模块 16 项 + 单测 + 覆盖率
#   ./scripts/healthcheck.sh asura-kafka --with-it    # 再加集成测试（会起容器）
#   ./scripts/healthcheck.sh asura-kafka --no-test    # 只跑静态 16 项
#
# 退出码：0 全绿；1 有 FAIL。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

if ! command -v mvn >/dev/null 2>&1; then
    export PATH="/Applications/IntelliJ IDEA.app/Contents/plugins/maven/lib/maven3/bin:$PATH"
fi

MODULE=""
WITH_IT=0
NO_TEST=0
WITH_DEPS=0
for arg in "$@"; do
    case "$arg" in
        --all) MODULE="" ;;
        --with-it) WITH_IT=1 ;;
        --no-test) NO_TEST=1 ;;
        --with-deps) WITH_DEPS=1 ;;
        -h|--help) awk 'NR > 1 && /^set -uo pipefail/{exit} NR > 1' "$0"; exit 0 ;;
        -*) echo "未知参数：$arg" >&2; exit 2 ;;
        *) MODULE="$arg" ;;
    esac
done

if [[ -n "$MODULE" && ! -d "$MODULE" ]]; then
    echo "模块不存在：$MODULE" >&2
    exit 2
fi

PASS=0
FAIL=0
declare -a RESULTS=()

record() { # $1=状态 $2=名称 $3=备注
    RESULTS+=("$1|$2|$3")
    if [[ "$1" == "PASS" ]]; then PASS=$((PASS + 1)); else FAIL=$((FAIL + 1)); fi
}

run_check() { # $1=显示名 $2=脚本 $3...=参数
    local name="$1"; shift
    local script="$1"; shift
    local out code
    out="$(bash "scripts/$script" "$@" 2>&1)"
    code=$?
    if [[ $code -eq 0 ]]; then
        record PASS "$name" ""
    else
        local brief
        brief="$(printf '%s\n' "$out" | grep -E '✗|缺口|不一致|残留|失败|命中|发现 [0-9]+ 处' | head -2 | tr '\n' ' ' | cut -c1-90)"
        record FAIL "$name" "${brief:-退出码 $code}"
        if [[ -n "${HEALTHCHECK_VERBOSE:-}" ]]; then
            printf '%s\n' "$out" | sed 's/^/      /'
        fi
    fi
}

echo "=============================================================="
if [[ -z "$MODULE" ]]; then
    # 不写死项数：项数由下面实际跑了多少条 run_check 决定，汇总行会打印出来（4.6.329）。
    echo "全仓静态体检"
else
    echo "模块体检：$MODULE"
fi
echo "时间：$(date '+%Y-%m-%d %H:%M:%S')"
echo "=============================================================="

T0=$(date +%s)

if [[ -z "$MODULE" ]]; then
    # 全仓：一次跑完（项数由下方实际条数决定，注释不写数字，4.6.329）
    run_check "包结构"        check-module-structure.sh
    run_check "端口标注"      check-doc-ports.sh
    run_check "BOM 覆盖"      check-bom-coverage.sh
    run_check "空壳测试"      check-empty-tests.sh --strict
    run_check "异常出口"      check-exception-exits.sh --strict
    run_check "错误信封"      check-error-envelope.sh --strict
    run_check "控制器 4xx"    check-controller-4xx.sh --strict
    run_check "框架文案"      check-framework-titles.sh
    run_check "骨架包"        check-skeleton-packages.sh --strict
    run_check "Jackson 代际"  check-jackson2-residue.sh --strict
    run_check "H2 残留"       check-h2-residue.sh --strict
    run_check "文档数字"      check-doc-numbers.sh --strict
    run_check "版本一致"      check-version-consistency.sh --strict
    run_check "配置键消费"    check-config-keys.sh --strict
    run_check "基线对齐"      check-baseline-modules.sh --strict
    run_check "测试卫生"      check-test-hygiene.sh --strict
    run_check "脚本参数"      check-doc-script-args.sh --strict
    run_check "测试可发现"    check-test-discovery.sh --strict
    run_check "守门完整性"    check-guardrail-integrity.sh --strict
    run_check "冒烟覆盖"      check-smoke-coverage.sh --strict
    run_check "变异分片"      check-mutation-shards.sh --strict
    run_check "发版闸门"      check-release-gate.sh --strict
    # 单测侧的 skipped：@Disabled / assumeTrue 不判失败，Maven 照样 SUCCESS（IT 侧有 check-it-not-skipped）
    run_check "跳过测试"      check-skipped-tests.sh --strict
    # 删容器的范围：filter 写错就是删掉用户的 asura-mysql / yc-* / yichen-*，不可逆
    run_check "清理范围"      check-container-cleanup-scope.sh --strict
    # 等价变异登记：登记了却不参与判定 = 分数被等价变异压穿基线，CI 随机红
    run_check "等价登记"      check-mutation-equivalents.sh --strict
    # 依赖最新版（末项）单独开关：它要打 repo1.maven.org，离线或断网时不该把整张体检表判红。
    if [[ $WITH_DEPS -eq 1 ]]; then
        run_check "依赖最新版"  check-deps-latest.sh --strict
    fi
else
    # 单模块：能限定的限定，不能的照跑全仓并标注
    run_check "包结构"        check-module-structure.sh "$MODULE"
    run_check "端口标注"      check-doc-ports.sh "$MODULE"
    run_check "Jackson 代际"  check-jackson2-residue.sh --strict "$MODULE"
    run_check "H2 残留"       check-h2-residue.sh --strict "$MODULE"
    run_check "测试卫生"      check-test-hygiene.sh --strict "$MODULE"
    # 文档数字依赖本次测试的报告，放到测试之后再判（--no-test 时只能看旧报告，见下）
    if [[ $NO_TEST -eq 1 ]]; then
        run_check "文档数字(NO_TEST，依据旧报告)" check-doc-numbers.sh --strict "$MODULE"
    fi
    run_check "骨架包"        check-skeleton-packages.sh --strict "$MODULE"
    run_check "BOM 覆盖[全仓项]"      check-bom-coverage.sh
    run_check "空壳测试[全仓项]"      check-empty-tests.sh --strict
    run_check "异常出口[全仓项]"      check-exception-exits.sh --strict
    run_check "错误信封[全仓项]"      check-error-envelope.sh --strict
    run_check "控制器 4xx[全仓项]"    check-controller-4xx.sh --strict
    run_check "框架文案[全仓项]"      check-framework-titles.sh
    # 版本一致是根 pom 与全仓文档/模块 pom 的对照，单模块切不出范围，只能整仓判
    run_check "版本一致[全仓项]"      check-version-consistency.sh --strict
    run_check "配置键消费[全仓项]"    check-config-keys.sh --strict
    run_check "基线对齐[全仓项]"      check-baseline-modules.sh --strict
    # 文档里的脚本调用散在全仓 md 里，切不出单模块范围
    run_check "脚本参数[全仓项]"      check-doc-script-args.sh --strict
    # 拾取范围由根 pom 的 surefire/failsafe 配置决定，跨模块判
    run_check "测试可发现[全仓项]"    check-test-discovery.sh --strict
    # 体检项/脚本入口的完整性是全局属性，切不出单模块范围
    run_check "守门完整性[全仓项]"    check-guardrail-integrity.sh --strict
    # 冒烟名单覆盖的是全仓"可启动模块"，单模块切不出范围
    run_check "冒烟覆盖[全仓项]"      check-smoke-coverage.sh --strict
    # 分片配置在 ci.yml，白名单与基线都是全仓文件，切不出单模块范围
    run_check "变异分片[全仓项]"      check-mutation-shards.sh --strict
    # 发版闸门是整仓串行的 8 步，切不出单模块范围
    run_check "发版闸门[全仓项]"      check-release-gate.sh --strict
    # 登记表是全仓口径（过期检查要对着全仓路径），单模块传模块名会把别人的登记判成过期
    run_check "跳过测试[全仓项]"      check-skipped-tests.sh --strict
    # 白名单是全仓脚本清单，单模块切不出范围
    run_check "清理范围[全仓项]"      check-container-cleanup-scope.sh --strict
    # 等价登记要对着源码与白名单核对，切不出单模块范围
    run_check "等价登记[全仓项]"      check-mutation-equivalents.sh --strict
fi

# ---- 单模块：单测 + 覆盖率 ----
if [[ -n "$MODULE" && $NO_TEST -eq 0 ]]; then
    echo
    echo "--------------------------------------------------------------"
    echo "单测 + 覆盖率：$MODULE"
    echo "--------------------------------------------------------------"
    rm -rf "$MODULE/target/surefire-reports" "$MODULE/target/failsafe-reports" \
           "$MODULE/target/site" "$MODULE/target/jacoco.exec"
    LOG="/tmp/healthcheck-${MODULE}-unit.log"
    if mvn -B -ntp -o -pl "$MODULE" -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false \
            verify -Pcoverage > "$LOG" 2>&1; then
        tests=$(grep -ho 'Tests run: [0-9]*' "$LOG" | tail -1 | grep -o '[0-9]*')
        record PASS "单元测试" "${tests:-0} 条"
    else
        brief="$(grep -E '<<< (FAILURE|ERROR)|Tests run:.*Failures: [1-9]' "$LOG" | head -2 | tr '\n' ' ' | cut -c1-90)"
        record FAIL "单元测试" "${brief:-见 $LOG}"
        echo "  日志：$LOG"
    fi

    JX="$MODULE/target/site/jacoco/jacoco.xml"
    if [[ -f "$JX" ]]; then
        cov=$(python3 - "$JX" <<'PY'
import sys, xml.etree.ElementTree as ET
r = ET.parse(sys.argv[1]).getroot()
c = {x.get('type'): (int(x.get('missed')), int(x.get('covered'))) for x in r.findall('counter')}
def p(t):
    m, cv = c.get(t, (0, 0))
    # 0/0 表示这段代码里没有分支（直线代码），不是"分支覆盖 0%"。
    # 早先返回 0.0，asura-admin 这种没有 if/else 的模块就被判成"分支 0.0%"，
    # 看起来像一条分支都没测到，实际是根本没有分支可测。
    return None if m + cv == 0 else cv * 100.0 / (m + cv)

def fmt(t):
    v = p(t)
    return "无" if v is None else f"{v:.1f}%"

print(f"行 {fmt('LINE')} 分支 {fmt('BRANCH')}")
PY
)
        record PASS "覆盖率" "$cov"
    else
        record FAIL "覆盖率" "没有 jacoco.xml（测试未通过？）"
    fi

    if [[ $WITH_IT -eq 1 ]]; then
        echo
        echo "--------------------------------------------------------------"
        echo "集成测试：${MODULE}（会起容器，结束后自动清理）"
        echo "--------------------------------------------------------------"
        rm -rf "$MODULE/target/failsafe-reports"
        LOG_IT="/tmp/healthcheck-${MODULE}-it.log"
        # 必须带 -Pintegration：failsafe 只声明在这个 profile 里，不加的话 IT 会被 surefire
        # 用 -Dtest 代跑一遍——日志一样绿，但 target/failsafe-reports 不更新，
        # 下面这步"文档数字"核对就会永远报"报告可能过期"（4.6.230 踩过）。
        if mvn -B -ntp -o -Pintegration -pl "$MODULE" -Dsurefire.skip=true -DskipITs=false \
                verify > "$LOG_IT" 2>&1; then
            tests=$(grep -ho 'Tests run: [0-9]*' "$LOG_IT" | tail -1 | grep -o '[0-9]*')
            record PASS "集成测试" "${tests:-0} 条"
        else
            brief="$(grep -E '<<< (FAILURE|ERROR)' "$LOG_IT" | head -2 | tr '\n' ' ' | cut -c1-90)"
            record FAIL "集成测试" "${brief:-见 $LOG_IT}"
            echo "  日志：$LOG_IT"
        fi
        echo
        echo "清理测试容器与孤儿匿名卷（容器按 label，卷只清无人引用的匿名卷）..."
        bash "$ROOT/scripts/clean-testcontainers.sh" | sed 's/^/  /'
    fi

    # 放在单测与 IT 都跑完之后：两边报告齐全，README 的"N 条单元 / N 条集成"才都能核对
    run_check "文档数字" check-doc-numbers.sh --strict "$MODULE"
fi

T1=$(date +%s)

echo
echo "=============================================================="
printf "  %-8s %-30s %s\n" "结果" "检查项" "备注"
echo "--------------------------------------------------------------"
for row in "${RESULTS[@]}"; do
    IFS='|' read -r st name note <<< "$row"
    printf "  %-8s %-30s %s\n" "$st" "$name" "$note"
done
echo "--------------------------------------------------------------"
# 项数 = 实际记录条数，加一项就不用到处改"13/14 项"这句话
echo "PASS ${PASS} / FAIL ${FAIL}（共 $((PASS + FAIL)) 项）     耗时 $((T1 - T0))s"
echo "=============================================================="

if [[ $FAIL -gt 0 ]]; then
    echo
    echo "下一步："
    echo "  HEALTHCHECK_VERBOSE=1 ./scripts/healthcheck.sh ${MODULE:-} 会打印失败项的完整输出"
    exit 1
fi
exit 0