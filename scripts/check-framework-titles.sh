#!/usr/bin/env bash
# 框架 4xx 的中文文案检查（第 9 项结构校验）。
#
# 背景：继承了 ResponseEntityExceptionHandler 的错误处理器，只覆写业务异常那几个方法时，
# 404/405/406/415/参数类型错会走父类默认实现——父类不翻译，直接把框架的英文 detail 与
# reason phrase 原样返回（"No static resource api/nope." / "Failed to convert 'x' with value: 'y'"）。
# 同一个服务的业务错误是中文、框架错误是英文，前端按 title 弹提示就得维护两套键，
# 而且那些英文里带着框架内部措辞。
#
# 判定：凡是 extends ResponseEntityExceptionHandler 的类，必须覆写 handleExceptionInternal。
# 现状未覆写的模块记在 baseline 里，逐轮消化；新增缺口直接失败。
#
# 用法：
#   bash scripts/check-framework-titles.sh             # 只拦新增缺口
#   bash scripts/check-framework-titles.sh --strict    # baseline 里的也算失败（清账时用）

set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

strict=0
[ "${1:-}" = "--strict" ] && strict=1

baseline_file="scripts/framework-titles-baseline.txt"
declare -A baseline=()
if [ -f "$baseline_file" ]; then
    while IFS= read -r line; do
        line="${line%%#*}"
        line="$(echo "$line" | tr -d '[:space:]')"
        [ -n "$line" ] && baseline["$line"]=1
    done < "$baseline_file"
fi

declare -A found=()
total=0
covered=0
while IFS= read -r file; do
    total=$((total + 1))
    module="${file#./}"; module="${module%%/*}"
    if grep -q "handleExceptionInternal" "$file"; then
        covered=$((covered + 1))
        continue
    fi
    found["$module"]="$file"
done < <(grep -rl "extends ResponseEntityExceptionHandler" --include=*.java . | sort)

fail=0
for module in "${!found[@]}"; do
    if [ -n "${baseline[$module]:-}" ] && [ "$strict" -eq 0 ]; then
        echo "  ${module} 未覆写（已在 baseline）"
    else
        echo "  [缺口] ${found[$module]}"
        fail=1
    fi
done

if [ "$strict" -eq 1 ]; then
    for module in "${!baseline[@]}"; do
        if [ -z "${found[$module]:-}" ]; then
            echo "  [已修复] ${module} — 可以从 ${baseline_file} 删掉这一行"
            fail=1
        fi
    done
fi

echo "框架文案检查：${total} 个 advice 继承 ResponseEntityExceptionHandler，${covered} 个覆写了 handleExceptionInternal。"
if [ "$fail" -ne 0 ]; then
    echo "框架文案检查失败：有 advice 会把英文原文回给客户端（严格模式：$([ "$strict" -eq 1 ] && echo 是 || echo 否)）。"
    exit 1
fi
echo "框架文案检查通过（严格模式：$([ "$strict" -eq 1 ] && echo 是 || echo 否)）。"
