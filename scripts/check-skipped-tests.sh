#!/usr/bin/env bash
# 体检：单元测试有没有被"跳过"当通过（第 23 项结构校验）。
#
# 为什么单独成一项：`@Disabled` 和 `Assumptions.assumeTrue(...)` 的产物是 **skipped**，不是 failure。
# surefire 的 `Tests run: N, Failures: 0, Errors: 0, Skipped: M` 里 M 不影响退出码，
# 于是：断言一次都没跑、测试条数照算（README 的"单元测试 N 条"仍然对得上）、
# 覆盖率可能还因为少了分支而变好看、四个 job 全绿。
#
# 集成测试侧已经有 check-it-not-skipped.sh（有 failsafe 报告时 skipped>0 即失败），
# 但 surefire 那一侧一直是空的——AGENTS.md 第 4 节红线第 3 条只写了"IT 静默跳过"。
#
# 判三件事：
#   1. 静态：src/test 下出现 @Disabled / assumeTrue / assumeFalse / @EnabledIf / @DisabledIf
#      等跳过写法，必须在 scripts/skipped-tests.txt 登记（路径 + 符号 + 理由），否则报错。
#   2. 报告：现存 surefire 报告里 skipped>0 的类，同样必须登记。没有报告时**明确打印"未核对"**，
#      不把"没核对"说成"没跳过"（干净 checkout 的 structure job 就是这种情况）。
#   3. 过期：登记表里的路径必须仍存在，且该文件里仍能看到这个符号；删了测试要顺手删登记。
#
# 用法：check-skipped-tests.sh [--strict] [--quiet] [模块]
#   --strict  有问题 exit 1（healthcheck 用它）
#   --quiet   只出汇总
#   模块      只查该模块（单模块体检时传）
# 退出码：0 无问题；1 有问题；2 参数错误 / 自检失败。

set -uo pipefail
cd "$(dirname "$0")/.." || exit 2

strict=0
quiet=0
module=""
for arg in "$@"; do
    case "$arg" in
        --strict) strict=1 ;;
        --quiet) quiet=1 ;;
        --help|-h)
            awk 'NR>1 && /^#/ {sub(/^# ?/, ""); print; next} NR>1 {exit}' "$0"
            exit 0
            ;;
        --*)
            echo "未知参数：${arg}（支持 --strict / --quiet / 模块名）" >&2
            exit 2
            ;;
        *) module="$arg" ;;
    esac
done

REG="scripts/skipped-tests.txt"
problems=0
report() {
    problems=$((problems + 1))
    [ "$quiet" -eq 1 ] || echo "  $1"
}

# ---- 0) 登记表 ----
if [ ! -f "$REG" ]; then
    echo "缺少登记表 ${REG}" >&2
    exit 2
fi
reg_rows=0
declare -A reg_paths=()
while IFS=$'\t' read -r path symbol reason; do
    case "$path" in ''|'#'*) continue ;; esac
    [ -n "$symbol" ] || continue
    reg_rows=$((reg_rows + 1))
    reg_paths["$path"]="${reg_paths[$path]:-}${symbol} "
done < "$REG"
if [ "$reg_rows" -lt 1 ]; then
    echo "自检失败：${REG} 里一条有效登记都没有（表头说明被当成数据，或被清空）" >&2
    exit 2
fi

# ---- 1) 静态：跳过写法必须登记 ----
# 命中：注解形态 @Disabled / @EnabledIf / @DisabledIf / @DisabledOnOs / @DisabledOnJre / @DisabledForTest，
#       以及 Assumptions.assumeTrue / assumeTrue( / assumeFalse 这类。
#       注解名允许带包名前缀（`@org.junit.jupiter.api.Disabled(...)` 是同一件事，
#       首版正则只认裸 `@Disabled`，反向验证时这种写法直接漏过去了）。
PATTERN='@([A-Za-z_][A-Za-z0-9_]*\.)*(Disabled|EnabledIf|DisabledIf|DisabledOnOs|DisabledOnJre|DisabledForTest)([^A-Za-z]|$)|(^|[^A-Za-z])assume(True|False)\('
scan_root="."
[ -n "$module" ] && scan_root="$module"
test_files=0
hit_lines=0
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
find "$scan_root" -type f -path '*/src/test/java/*' -name '*.java' -not -path '*/target/*' -print0 \
    | while IFS= read -r -d '' f; do
        grep -nE "$PATTERN" "$f" 2>/dev/null | sed "s|^|${f}\t|"
    done > "$tmp"

while IFS=$'\t' read -r file rest; do
    [ -n "${file:-}" ] || continue
    lineno="${rest%%:*}"
    content="${rest#*:}"
    hit_lines=$((hit_lines + 1))
    # 提取本行的关键字，用登记表的符号做匹配（长名优先，@DisabledOnOs 不能被当成 @Disabled；
    # 带包名前缀的 FQN 写法只看最后一段注解名）
    symbol=""
    case "$content" in
        *DisabledForTest*) symbol="@DisabledForTest" ;;
        *DisabledOnOs*) symbol="@DisabledOnOs" ;;
        *DisabledOnJre*) symbol="@DisabledOnJre" ;;
        *EnabledIf*) symbol="@EnabledIf" ;;
        *DisabledIf*) symbol="@DisabledIf" ;;
        *assumeTrue*) symbol="assumeTrue" ;;
        *assumeFalse*) symbol="assumeFalse" ;;
        *Disabled*) symbol="@Disabled" ;;
        *) symbol="未识别" ;;
    esac
    path="${file#./}"
    if [ -z "${reg_paths[$path]+x}" ]; then
        report "${path}:${lineno} 用了 ${symbol} 跳过测试，但 ${REG} 里没有这个文件的登记（跳过不等于通过）"
    elif [[ " ${reg_paths[$path]} " != *" ${symbol} "* ]]; then
        report "${path}:${lineno} 用了 ${symbol}，而登记表里这个文件登记的是：${reg_paths[$path]}"
    fi
done < "$tmp"

# ---- 2) 报告：skipped>0 的类必须登记 ----
# 干净 checkout 上没有任何 target/，这一维度无从核对——明确说出来，不算通过。
report_dirs=0
rep_dir_scan="."
[ -n "$module" ] && rep_dir_scan="$module"
while IFS= read -r d; do
    [ -n "$d" ] || continue
    report_dirs=$((report_dirs + 1))
done < <(find "$rep_dir_scan" -type d -path '*/target/surefire-reports' -not -path '*/target/*/target/*' 2>/dev/null)

skipped_classes=0
if [ "$report_dirs" -eq 0 ]; then
    [ "$quiet" -eq 1 ] || echo "  提示：没有 surefire 报告（干净检出或还没跑测试），报告维度未核对——不是通过"
else
    while IFS= read -r x; do
        [ -n "$x" ] || continue
        f="${x%%|*}"
        n="${x##*|}"
        skipped_classes=$((skipped_classes + n))
        cls="$(basename "$f" .xml)"
        cls="${cls#TEST-}"
        short="${cls##*.}"
        found=0
        for p in "${!reg_paths[@]}"; do
            if [ "$(basename "$p" .java)" = "$short" ]; then
                found=1
                break
            fi
        done
        if [ "$found" -eq 0 ]; then
            report "${f} 有 ${n} 条跳过，但 ${REG} 里没有 ${short} 的登记"
        fi
    done < <(python3 - "$rep_dir_scan" <<'PY'
import os, re, sys
# 用 os.walk 而不是 glob：glob 的 ** 不进以 . 开头的目录，而 find 会进——
# 两个维度口径必须一致，否则报告维度会漏掉一部分报告却照样打印"通过"。
root = sys.argv[1]
for dirpath, dirnames, filenames in os.walk(root):
    if not dirpath.endswith(os.path.join('target', 'surefire-reports')):
        continue
    for fn in filenames:
        if not (fn.startswith('TEST-') and fn.endswith('.xml')):
            continue
        f = os.path.join(dirpath, fn)
        head = open(f, encoding='utf-8', errors='ignore').read(4000)
        m = re.search(r'<testsuite\b[^>]*\bskipped="(\d+)"', head)
        if m and int(m.group(1)) > 0:
            print(f"{f}|{m.group(1)}")
PY
)
fi

# ---- 3) 登记表过期 ----
for p in "${!reg_paths[@]}"; do
    if [ ! -f "$p" ]; then
        report "${REG} 登记的 ${p} 已经不存在（测试删了就删登记，否则这张表会越长越假）"
        continue
    fi
    for sym in ${reg_paths[$p]}; do
        core="${sym#@}"
        # 只认"词边界"匹配：@Disabled 不该因为文件里有 DisabledOnOs 就算数；
        # 带包名前缀的写法（@org.junit.jupiter.api.Disabled）也能命中 core。
        if ! grep -qE "(^|[^A-Za-z])${core}([^A-Za-z]|\$)" "$p" 2>/dev/null; then
            report "${REG} 登记的 ${p} 里已经看不到 ${sym} 了"
        fi
    done
done

# ---- 自检 ----
test_files=$(find "$scan_root" -type f -path '*/src/test/java/*' -name '*.java' -not -path '*/target/*' 2>/dev/null | wc -l | tr -d ' ')
# 全仓下限 50；单模块模式（体检的第二分支）本来就可能只有几个测试类，下限降到 1，
# 否则"单模块体检"会在这一项上因为"文件太少"直接报错。
min_files=50
[ -n "$module" ] && min_files=1
if [ "$test_files" -lt "$min_files" ]; then
    echo "自检失败：只扫到 ${test_files} 个测试源文件（下限 ${min_files}），扫描路径可能不对" >&2
    exit 2
fi
# 这条自检只在全仓模式成立：单模块可能一处跳过写法都没有，而登记表里登记的是别的模块。
if [ -z "$module" ] && [ "$hit_lines" -eq 0 ] && [ "$reg_rows" -gt 0 ]; then
    echo "自检失败：一个跳过写法都没命中，但登记表里有 ${reg_rows} 条——正则或路径失效了" >&2
    exit 2
fi

if [ "$problems" -ne 0 ]; then
    echo "跳过测试检查：${hit_lines} 处跳过写法、${skipped_classes} 条报告级跳过里有 ${problems} 处没交代。"
    echo "  修法二选一：把跳过改成真断言（或删掉这条测试）；确有理由就登记到 ${REG} 并写清为什么另一种环境另有覆盖。"
    [ "$strict" -eq 1 ] && exit 1
    exit 0
fi

[ "$quiet" -eq 1 ] || echo "跳过测试检查通过：${hit_lines} 处跳过写法全部登记在案；测试源文件 ${test_files} 个、surefire 报告目录 ${report_dirs} 个。"
