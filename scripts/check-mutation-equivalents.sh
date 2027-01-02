#!/usr/bin/env bash
# 体检：等价变异登记表是不是真在起作用（第 25 项结构校验）。
#
# 为什么单独成一项：PIT 判"存活"的变异里，有一类**删掉也改不了程序行为**（等价的）——
# 比如 `parseTerm()` 返回时已经把空白吃干净了，后面再 `skipSpaces()` 就是空操作，
# 补多少断言都杀不掉。这类只能登记在 scripts/mutation-equivalents.txt 里说明理由。
#
# 危险点在于：登记表"看起来在管"，实际上可能**一行都没参与判定**。这轮之前就是这样——
# 脚本只用 `grep -c` 数了个条数打印出来当提示，判定仍然拿裸分数比基线，于是：
#   · 登记过的等价变异照样把分数压到基线以下 → CI 随机红（同一次提交本地 349/362 过、CI 348/362 挂）；
#   · 人看到"已登记"却还是红，就学会忽略红灯，或去调基线——守门当场失效。
#
# 判四件事：
#   1. 判定链还在：mutation-check.sh 必须把等价表读进判定（EQ_HIT / JUDGE_SCORE），
#      不允许退回"只打印条数"。
#   2. 登记格式：模块<TAB>类.方法:行号<TAB>理由，理由至少 20 字（"TODO"式登记等于没登记）。
#   3. 位置真实：类文件在该模块 src/main/java 下存在、方法名在文件里、登记行号不超过文件行数
#      （代码删了或挪了，登记就是废纸，必须跟着改）。
#   4. 模块在变异白名单里：给不跑变异的模块写等价登记没有意义。
#
# 用法：check-mutation-equivalents.sh [--strict] [--quiet] [模块]
#   --strict  有问题 exit 1（healthcheck 用它）
#   --quiet   只出汇总
#   模块      只查该模块（单模块体检时传）
# 退出码：0 无问题；1 有问题；2 参数错误 / 自检失败。

set -uo pipefail
cd "$(dirname "$0")/.." || exit 2

EQ="scripts/mutation-equivalents.txt"
MC="scripts/mutation-check.sh"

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

problems=0
note() { echo "$*" >&2; problems=$((problems + 1)); }

[ -f "$EQ" ] || { echo "自检失败：找不到 ${EQ}" >&2; exit 2; }
[ -f "$MC" ] || { echo "自检失败：找不到 ${MC}" >&2; exit 2; }

# 1. 判定链：等价表必须被读进判定，不允许退回"只打印条数当提示"。
if ! grep -q 'EQUIVALENTS="scripts/mutation-equivalents.txt"' "$MC"; then
    note "- [判定链] ${MC} 里没有 EQUIVALENTS=\"scripts/mutation-equivalents.txt\"，等价表可能被改名或弃用。"
fi
for token in EQ_HIT JUDGE_SCORE; do
    grep -qw "$token" "$MC" || note "- [判定链] ${MC} 里不再引用 \${${token}}，等价变异又回到「只登记不生效」了。"
done

# 变异白名单（模块名清单），用来判断登记是否给了一个根本不跑变异的模块。
mapfile -t WHITELIST < <(awk '/^MUTATION_MODULES=\(/{f=1;next} f&&/^\)/{exit} f{gsub(/[[:space:]]/,""); if($0!=""&&$0!~/^#/) print}' "$MC")
[ "${#WHITELIST[@]}" -ge 20 ] || { echo "自检失败：从 ${MC} 只解析出 ${#WHITELIST[@]} 个变异模块（下限 20）" >&2; exit 2; }

rows=0
checked=0
mods_report=""
while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in ''|'#'*) continue ;; esac
    rows=$((rows + 1))
    lineno=$rows

    mod=$(printf '%s' "$line" | cut -f1)
    pos=$(printf '%s' "$line" | cut -f2)
    reason=$(printf '%s' "$line" | cut -f3- | sed 's/^[[:space:]]*//;s/[[:space:]]*$//')

    if [ -n "$module" ] && [ "$mod" != "$module" ]; then
        continue
    fi

    if [ -z "$pos" ] || [ -z "$reason" ]; then
        note "- [格式] 第 ${lineno} 行少于三段（模块<TAB>位置<TAB>理由）：${line:0:60}"
        continue
    fi
    if [ "${#reason}" -lt 20 ]; then
        note "- [理由] 第 ${lineno} 行（${mod} ${pos}）理由只有 ${#reason} 个字，要写清「为什么删了这行调用也改不了行为」。"
    fi
    # 方法名允许出现 $：PIT 对 lambda 里的变异记的是 `lambda$connect$1` 这种合成名，
    # 源码里当然搜不到，下面按"合成方法"跳过方法名核对，只核行号。
    if ! printf '%s' "$pos" | grep -qE '^[A-Za-z_][A-Za-z0-9_]*\.[A-Za-z_$][A-Za-z0-9_$]*:[0-9]+$'; then
        note "- [位置] 第 ${lineno} 行位置不是「类.方法:行号」：${pos}"
        continue
    fi

    cls=${pos%%.*}
    method=${pos#*.}
    method=${method%:*}
    ln=${pos##*:}

    if ! printf '%s\n' "${WHITELIST[@]}" | grep -qx "$mod"; then
        note "- [白名单] 第 ${lineno} 行给 ${mod} 写了等价登记，但它不在 mutation-check.sh 的 MUTATION_MODULES 里（不跑变异，登记无意义）。"
        continue
    fi

    src=$(find "$mod" -path '*/src/main/java/*' -name "${cls}.java" 2>/dev/null | head -1)
    if [ -z "$src" ]; then
        note "- [源码] 第 ${lineno} 行 ${mod} 下找不到 ${cls}.java（类改名或删了，登记要跟着改）。"
        continue
    fi
    case "$method" in
        *'$'*) : ;;
        *)
            if ! grep -q "${method}" "$src" 2>/dev/null; then
                note "- [源码] 第 ${lineno} 行 ${src} 里没有方法 ${method}（方法改名了）。"
                continue
            fi
            ;;
    esac
    total_lines=$(wc -l < "$src" | tr -d ' ')
    if [ "$ln" -gt "$total_lines" ]; then
        note "- [行号] 第 ${lineno} 行登记的 ${cls}.${method}:${ln} 超出 ${src} 的 ${total_lines} 行（代码缩了，行号过期）。"
        continue
    fi

    checked=$((checked + 1))
    case "$mods_report" in *"|$mod|"*) ;; *) mods_report="${mods_report}|${mod}|" ;; esac
done < "$EQ"

if [ -z "$module" ] && [ "$rows" -lt 50 ]; then
    echo "自检失败：只解析到 ${rows} 条等价登记（下限 50），文件被清空或格式全坏了" >&2
    exit 2
fi
if [ -n "$module" ] && [ "$rows" -lt 1 ]; then
    echo "自检失败：${EQ} 一条登记都没有" >&2
    exit 2
fi

if [ "$problems" -ne 0 ]; then
    echo "等价变异登记检查：${checked} 条核对通过，${problems} 处有问题。"
    echo "  修法：登记必须写清理由并指向真实存在的「类.方法:行号」；已经补测试杀掉的、或代码改过行号的，把登记删掉或改正。"
    [ "$strict" -eq 1 ] && exit 1
    exit 0
fi

[ "$quiet" -eq 1 ] || echo "等价变异登记检查通过：${checked} 条登记格式合规、位置与源码对得上，且 mutation-check.sh 确实按登记扣除了存活（不是只打印条数）。"
