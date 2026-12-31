#!/usr/bin/env bash
# 文档里的脚本命令参数是否真被脚本支持（第 18 项结构校验）。
#
# 背景：文档里到处是"跑 ./scripts/xxx.sh --strict"。脚本改了参数名、或者当初就照抄了别家脚本的
# 写法，命令照样能跑完、退出码 0——因为 bash 不校验未知参数，`--strict` 落在 $1 上没人看。
# 于是"跑一遍严格模式"其实什么都没做，人还以为闸门过了。
#
# 实测到的那一处：TESTING.md 第 16 条写 `check-framework-titles.sh --strict`，而该脚本只认
# `--lenient`（默认就是严格模式）。传 --strict 不报错、行为也不变，但这条命令是假的。
#
# 判定：文档（.md，排除 docs/history 归档）里出现的 `scripts/<名字>.sh` 调用，其后的
# `--flag` 必须在该脚本正文里出现过；脚本本身必须存在。带值参数（`--show 5`）的 `--flag`
# 同样按"正文出现过"判，不看取值。
#
# 反向自检：本脚本自己也必须接受 --strict / --quiet，否则会先被自己判红（第 3 条自检点）。
#
# 用法：check-doc-script-args.sh [--strict]
#   默认只报不改退出码；--strict（healthcheck 用它）有问题即 exit 1。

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

MIN_CALLS=50

problems=0
report() {
    problems=$((problems + 1))
    [ "$quiet" -eq 1 ] || echo "  $1"
}

# 1) 收集脚本清单与正文
declare -A script_body=()
for f in scripts/*.sh; do
    [ -f "$f" ] || continue
    script_body["$(basename "$f")"]=$(cat "$f")
done
if [ "${#script_body[@]}" -lt 10 ]; then
    echo "自检失败：scripts/ 下只找到 ${#script_body[@]} 个脚本，解析路径不对？" >&2
    exit 1
fi

# 2) 扫文档里的调用
calls=0
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
# MODULE_REVIEW.md 是只增不改的台账，正文里会引用历史命令（含当时写错的反例），整文件跳过；
# docs/history 是归档，同上。
find . -name '*.md' -not -path './.git/*' -not -path '*/target/*' -not -path './docs/history/*' \
    -not -path './MODULE_REVIEW.md' -print0 \
    | while IFS= read -r -d '' doc; do
        awk -v doc="$doc" '{ printf "%s\t%d\t%s\n", doc, NR, $0 }' "$doc"
    done > "$tmp"

while IFS=$'\t' read -r doc lineno line; do
    # 逐条调用：scripts/名字.sh 后面跟到本行结束
    rest="$line"
    while [[ "$rest" =~ scripts/([a-z0-9._-]+\.sh)(.*) ]]; do
        name="${BASH_REMATCH[1]}"
        tail="${BASH_REMATCH[2]}"
        calls=$((calls + 1))
        if [ -z "${script_body[$name]+x}" ]; then
            report "${doc}:${lineno} 调用了不存在的脚本 scripts/${name}"
        else
            body="${script_body[$name]}"
            # 该调用片段里出现的 --flag（遇到 | 或反引号视为片段结束）
            frag="${tail%%\`*}"
            frag="${frag%%|*}"
            for flag in $(printf '%s' "$frag" | grep -oE '(^|[[:space:]])--[a-z][a-z0-9-]*' | sed 's/^[[:space:]]*//'); do
                case "$flag" in
                    --) continue ;;
                esac
                if [[ "$body" != *"$flag"* ]]; then
                    report "${doc}:${lineno} 传了 ${name} 不认的参数 ${flag}"
                fi
            done
        fi
        rest="$tail"
    done
done < "$tmp"

if [ "$calls" -lt "$MIN_CALLS" ]; then
    echo "自检失败：只解析到 ${calls} 处 scripts 调用（下限 ${MIN_CALLS}），解析规则可能失效了" >&2
    exit 1
fi

if [ "$problems" -ne 0 ]; then
    echo "文档脚本参数检查：${calls} 处调用里有 ${problems} 处对不上（参数没被脚本支持，或脚本不存在）。"
    echo "  修法二选一：文档改成脚本真正认的参数；或脚本真的补上这个参数并说明语义。"
    [ "$strict" -eq 1 ] && exit 1
    exit 0
fi

echo "文档脚本参数检查通过：${calls} 处 scripts 调用，参数全部被对应脚本支持。"
