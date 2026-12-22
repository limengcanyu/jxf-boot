#!/usr/bin/env bash
# 检查「兜底异常处理器有没有把框架异常吞成 500」。
#
# 背景：一个 @RestControllerAdvice 只要写了 @ExceptionHandler(Exception.class)，
# 所有没人显式接的框架异常都会落到这条兜底里 —— 状态码统一变成 500「服务器内部错误」。
# 已经在 4 个模块上实证过（asura-flowable、asura-ai、asura-caffeine、asura-basic）：
#   - GET 打 POST 接口            → 500（应为 405）
#   - 不带 Content-Type 发 JSON   → 500（应为 415）
#   - 请求不存在的路径            → 500（应为 404）
# 调用方收到 500 会按"服务故障"重试和告警，方向完全错；405/415 又恰恰是最常见的调用方手误。
#
# 判定：一个带 Exception 兜底的 handler 类，必须满足下面之一
#   1. 继承 ResponseEntityExceptionHandler（框架异常由父类按语义处理）
#   2. 显式接住 NoResourceFoundException、HttpRequestMethodNotSupportedException、
#      HttpMediaTypeNotSupportedException 三条
#   3. 兜底里判断 instanceof ErrorResponse 且 4xx 时原样转发状态码
#      （asura-postgresql 就是这么写的：状态码本来就是对的，不会变 500；此时它只算"文案不统一"，
#       不算"把客户端错误洗成服务端故障"，故不判为缺口 —— 该模块仍单独补了三条显式 handler 统一中文文案）
#
# WebFlux 模块（WebFlux/Netty 栈）的框架异常是另一套类：
#   405 org.springframework.web.server.MethodNotAllowedException
#   415 org.springframework.web.server.UnsupportedMediaTypeStatusException
#   404 org.springframework.web.reactive.resource.NoResourceFoundException（与 MVC 同名不同包）
# 只按 MVC 类名判会把它们全报成缺口（asura-redis-reactive 在 4.6.111 补兜底后就是被这样误判的），
# 所以 405/415 两条各认两个类名。
#
# 只看真正的 @ExceptionHandler 注解，不匹配 javadoc 里的 {@code ...} 引用；
# 也只在注解的参数里比类名，所以 RuntimeException.class 这类"名字带 Exception"的
# 普通兜底不会被当成 Exception 兜底。
#
# 用法：
#   ./scripts/check-exception-exits.sh            # 只报告，不失败
#   ./scripts/check-exception-exits.sh --strict   # 未列入 baseline 的缺口就算失败
#
# baseline 文件：scripts/exception-exits-baseline.txt
#   一行一个模块名，表示"已知还没接齐"。修好一个就从里面删一行 —— 它是棘轮，只减不增。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASELINE="$ROOT/scripts/exception-exits-baseline.txt"
STRICT=0
[[ "${1:-}" == "--strict" ]] && STRICT=1

declare -A BASELINED=()
if [[ -f "$BASELINE" ]]; then
    while IFS= read -r line; do
        [[ -z "${line// }" || "$line" == \#* ]] && continue
        BASELINED["$(echo "$line" | tr -d '[:space:]')"]=1
    done < "$BASELINE"
fi

# 这个文件里所有 @ExceptionHandler 的参数类名，一行一个
caught_types() {
    grep -vE '^[[:space:]]*(\*|/\*|//)' -- "$1" \
        | tr '\n' ' ' \
        | grep -oE '@ExceptionHandler\([^)]*\)' \
        | tr ',{}()' '\n' \
        | sed 's/\.class//; s/[[:space:]]//g' \
        | grep -vE '^$|^@ExceptionHandler$'
}

total=0
gaps=0
new_gaps=0
report=""

while IFS= read -r file; do
    rel="${file#"$ROOT"/}"
    module="${rel%%/*}"

    types="$(caught_types "$file")"
    grep -qx 'Exception' <<< "$types" || continue   # 没写 Exception 兜底的不管
    total=$((total + 1))

    if grep -q "extends ResponseEntityExceptionHandler" "$file"; then
        continue
    fi
    # 兜底里按 ErrorResponse 转发 4xx：状态码不会被洗成 500，不算出口缺失
    if grep -q "instanceof ErrorResponse" "$file"; then
        continue
    fi

    missing=()
    grep -qx 'NoResourceFoundException' <<< "$types" || missing+=("404")
    grep -qxE 'HttpRequestMethodNotSupportedException|MethodNotAllowedException' <<< "$types" \
        || missing+=("405")
    grep -qxE 'HttpMediaTypeNotSupportedException|UnsupportedMediaTypeStatusException' <<< "$types" \
        || missing+=("415")
    [[ ${#missing[@]} -eq 0 ]] && continue

    gaps=$((gaps + 1))
    if [[ -n "${BASELINED[$module]:-}" ]]; then
        status="(已在 baseline)"
    else
        status="(未列入 baseline)"
        new_gaps=$((new_gaps + 1))
    fi
    report+="$(printf '  %-42s 缺 %-12s %-16s %s' \
        "$module" "$(IFS=/; echo "${missing[*]}")" "$status" "$(basename "$file")")"$'\n'
done < <(grep -rl '^[[:space:]]*@ExceptionHandler(' --include=*.java "$ROOT"/*/src/main/java 2>/dev/null | sort)

echo "扫描 $total 个带 Exception 兜底的 handler，$gaps 个出口不完整："
if [[ -n "$report" ]]; then
    printf '%s' "$report"
else
    echo "  （无）"
fi

if [[ $STRICT -eq 1 && $new_gaps -gt 0 ]]; then
    echo
    echo "严格模式失败：$new_gaps 个模块的缺口不在 baseline 里。"
    echo "要么补齐 404/405/415 的显式出口，要么在 $BASELINE 登记（只用于存量）。"
    exit 1
fi

echo
echo "异常出口检查通过（严格模式：$([[ $STRICT -eq 1 ]] && echo 是 || echo 否)）。"
