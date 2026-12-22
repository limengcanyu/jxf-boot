#!/usr/bin/env bash
# 检查控制器里有没有"自己拼 4xx 响应"——那种响应不经过 @RestControllerAdvice。
#
# 背景：错误信封（{error,status} / problem+json）是 advice 产出的。控制器里写
#   return ResponseEntity.notFound().build();
# 状态码对，但**响应没有 body、也没有 Content-Type**：前端按信封解析拿到空串，只能自己编文案。
# asura-ai 在 4.6.112 实测过 5 处（GET/PUT 文档、文档全文、分类按 id、后台用户），
# 全都是 `status().isNotFound()` 断言看不出来的——状态码断言对"形状错"完全免疫。
#
# 判定：控制器文件里出现下列任一写法即视为缺口
#   ResponseEntity.notFound() / badRequest() / unprocessableEntity() 后接 .build()
#   .status(HttpStatus.X) / .status(4xx) 后接 .build()
# 5xx 的 .build() 也算缺口（同样绕过信封），但走同一条判定。
#
# 不看 javadoc：注释行（* / //）先被剔掉再匹配。
#
# 用法：
#   ./scripts/check-controller-4xx.sh            # 只报告
#   ./scripts/check-controller-4xx.sh --strict   # 未列入 baseline 的缺口算失败
#
# baseline：scripts/controller-4xx-baseline.txt（棘轮，修好一个删一行，只减不增）
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASELINE="$ROOT/scripts/controller-4xx-baseline.txt"
STRICT=0
[[ "${1:-}" == "--strict" ]] && STRICT=1

declare -A BASELINED=()
if [[ -f "$BASELINE" ]]; then
    while IFS= read -r line; do
        [[ -z "${line// }" || "$line" == \#* ]] && continue
        BASELINED["$(echo "$line" | tr -d '[:space:]')"]=1
    done < "$BASELINE"
fi

total=0
gaps=0
new_gaps=0
report=""

while IFS= read -r file; do
    rel="${file#"$ROOT"/}"
    module="${rel%%/*}"
    total=$((total + 1))

    hits="$(grep -vE '^[[:space:]]*(\*|/\*|//)' -- "$file" \
        | grep -nE '(notFound|badRequest|unprocessableEntity)\(\)[[:space:]]*\.build\(\)|\.status\([^)]*\)[[:space:]]*\.build\(\)' || true)"
    [[ -z "$hits" ]] && continue

    gaps=$((gaps + 1))
    if [[ -n "${BASELINED[$module]:-}" ]]; then
        status_text="(已在 baseline)"
    else
        status_text="(未列入 baseline)"
        new_gaps=$((new_gaps + 1))
    fi
    count=$(printf '%s\n' "$hits" | wc -l | tr -d ' ')
    report+="$(printf '  %-42s %s 处 %-18s %s' "$module" "$count" "$status_text" "$(basename "$file")")"$'\n'
done < <(grep -rl 'ResponseEntity' --include='*Controller.java' "$ROOT"/*/src/main/java 2>/dev/null | sort)

echo "扫描 $total 个控制器文件，$gaps 个存在"自己拼响应"的出口："
if [[ -n "$report" ]]; then
    printf '%s' "$report"
else
    echo "  （无）"
fi

if [[ $STRICT -eq 1 && $new_gaps -gt 0 ]]; then
    echo
    echo "严格模式失败：$new_gaps 个模块的缺口不在 baseline 里。"
    echo "改成抛异常交给 advice（如 ResourceNotFoundException），或在 $BASELINE 登记（只用于存量）。"
    exit 1
fi

echo
echo "控制器 4xx 出口检查通过（严格模式：$([[ $STRICT -eq 1 ]] && echo 是 || echo 否)）。"