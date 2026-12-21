#!/usr/bin/env bash
# 检查「同一个 Web 接口的错误响应是不是同一套形状」。
#
# 背景：`check-exception-exits.sh` 只回答一个问题——4xx 会不会被 Exception 兜底洗成 500。
# 它查不出另一半：handler 只接了业务异常（400），框架自己抛的 404/405/415 没人接，
# 于是同一个接口出现两套形状：
#   400 → {"error":"bad-request","message":"..."}          （模块自己的信封）
#   404 → {"timestamp":"...","status":404,"error":"Not Found","path":"..."}  （Spring 默认）
# 后者 `error` 还是英文原因短语，前端按 `error` 判类型就得维护两套映射，文案也没法统一交给后端。
# 已在 asura-tree（4.6.87）、asura-hutool（4.6.88）实证。
#
# 判定：一个 @RestControllerAdvice / @ControllerAdvice 类，必须满足下面之一
#   1. 继承 ResponseEntityExceptionHandler
#      —— 框架异常由父类按语义处理，形状由父类统一（WebFlux 的同名类同样算）
#   2. 显式接住 NoResourceFoundException（WebFlux 是 NoResourceFoundException 的兄弟，
#      老 MVC 是 NoHandlerFoundException）、405（MVC：HttpRequestMethodNotSupportedException；
#      WebFlux：MethodNotAllowedException）、415（MVC：HttpMediaTypeNotSupportedException；
#      WebFlux：UnsupportedMediaTypeStatusException）三条
#
# MVC 与 WebFlux 的框架 4xx 是两批不同的类，只认 MVC 那套名字会把 WebFlux 模块全部误报成缺口
# （asura-redis-reactive 4.6.95 实证），所以两边名字都接受。
#
# 只对「HTTP 约定层」的 advice 做判定。像 RateLimitExceptionHandler、
# ResilienceExceptionHandler 这种只处理某一个业务异常的类，它们不承担"兜住框架 4xx"的职责，
# 同样会出现在扫描结果里，需要人工判断后登记到 baseline —— 宁可多问一句，不要默认放过。
#
# 用法：
#   ./scripts/check-error-envelope.sh            # 只报告，不失败
#   ./scripts/check-error-envelope.sh --strict   # 未列入 baseline 的缺口就算失败
#
# baseline 文件：scripts/error-envelope-baseline.txt
#   一行一个模块名，表示"已知形状还没统一"。补齐一个就删一行 —— 它是棘轮，只减不增。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASELINE="$ROOT/scripts/error-envelope-baseline.txt"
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
no_order=0
report=""

while IFS= read -r file; do
    rel="${file#"$ROOT"/}"
    module="${rel%%/*}"
    total=$((total + 1))

    if grep -q "extends ResponseEntityExceptionHandler" "$file"; then
        continue
    fi

    missing=()
    grep -q "NoResourceFoundException\|NoHandlerFoundException" "$file" || missing+=("404")
    grep -q "HttpRequestMethodNotSupportedException\|MethodNotAllowedException" "$file" || missing+=("405")
    grep -q "HttpMediaTypeNotSupportedException\|UnsupportedMediaTypeStatusException" "$file" || missing+=("415")
    [[ ${#missing[@]} -eq 0 ]] && continue

    gaps=$((gaps + 1))
    if [[ -n "${BASELINED[$module]:-}" ]]; then
        status="(已在 baseline)"
    else
        status="(未列入 baseline)"
        new_gaps=$((new_gaps + 1))
    fi
    report+="$(printf '  %-42s 缺 %-12s %-16s %s' \
        "$module" "$(IFS=,; echo "${missing[*]}")" "$status" "$(basename "$file")")"$'\n'
done < <(grep -rl '^[[:space:]]*@\(Rest\)\?ControllerAdvice' --include=*.java "$ROOT"/*/src/main/java 2>/dev/null | sort)

# @Order 只是风险提示，不算缺口：没有它时框架异常归属不确定，但结果仍然可能正确
while IFS= read -r file; do
    rel="${file#"$ROOT"/}"
    module="${rel%%/*}"
    grep -q "@Order" "$file" || no_order=$((no_order + 1))
done < <(grep -rl '^[[:space:]]*@\(Rest\)\?ControllerAdvice' --include=*.java "$ROOT"/*/src/main/java 2>/dev/null | sort)

echo "扫描 $total 个 ControllerAdvice，$gaps 个没把框架 4xx 收进同一套信封："
if [[ -n "$report" ]]; then
    printf '%s' "$report"
else
    echo "  （无）"
fi
echo "  另有 $no_order 个没写 @Order（风险提示，不计入缺口：没写时框架异常归属不确定）"

if [[ $STRICT -eq 1 && $new_gaps -gt 0 ]]; then
    echo
    echo "严格模式失败：$new_gaps 个模块的形状缺口不在 baseline 里。"
    echo "要么显式接住 404/405/415，要么在 $BASELINE 登记（只用于存量）。"
    exit 1
fi

echo
echo "错误信封检查通过（严格模式：$([[ $STRICT -eq 1 ]] && echo 是 || echo 否)）。"