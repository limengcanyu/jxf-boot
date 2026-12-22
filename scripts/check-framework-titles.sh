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
#
# 2026-12 第六轮已把 baseline 清空（最后一家 asura-statemachine 补齐），所以现在默认就是严格模式：
# 任何未覆写的 advice 直接失败。--lenient 只留给"临时要不要放开"的排查场景，不要提交带它的调用。

set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

strict=1
[ "${1:-}" = "--lenient" ] && strict=0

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

# baseline 若又出现"记了但已经修好"的行，说明文件没跟着更新，同样算失败
for module in "${!baseline[@]}"; do
    if [ -z "${found[$module]:-}" ]; then
        echo "  [已修复] ${module} — 可以从 ${baseline_file} 删掉这一行"
        fail=1
    fi
done

echo "框架文案检查：${total} 个 advice 继承 ResponseEntityExceptionHandler，${covered} 个覆写了 handleExceptionInternal。"
if [ "$fail" -ne 0 ]; then
    echo "框架文案检查失败：有 advice 会把英文原文回给客户端（严格模式：$([ "$strict" -eq 1 ] && echo 是 || echo 否)）。"
    exit 1
fi
echo "框架文案检查通过（严格模式：$([ "$strict" -eq 1 ] && echo 是 || echo 否)）。"
