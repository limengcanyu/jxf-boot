#!/usr/bin/env bash
# 模块内包结构检查。
#
# 把 MODULE_REVIEW.md 第 3 节第 5 步（类结构优化）的判定条件变成可执行规则，
# 避免"文档写了但没人查"。只扫主代码，不扫测试。
#
# 用法：
#   ./scripts/check-module-structure.sh                # 全仓
#   ./scripts/check-module-structure.sh asura-kafka    # 单模块
#   ./scripts/check-module-structure.sh a b c          # 多个模块
#
# 退出码：0 全部合规；1 有违规。

set -uo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root" || exit 2

if [ "$#" -gt 0 ]; then
    module_list=("$@")
else
    module_list=()
    for d in asura-*/; do
        module_list+=("${d%/}")
    done
fi

violations=0
checked_modules=0

violate() {
    # $1 模块  $2 文件  $3 原因
    printf '  %-46s %s\n' "$2" "$3"
    violations=$((violations + 1))
}

# 取 package 声明；没有 package 视为默认包，直接报
read_package() {
    grep -m1 -E '^[[:space:]]*package[[:space:]]+' "$1" 2>/dev/null \
        | sed -E 's/^[[:space:]]*package[[:space:]]+//; s/[[:space:]]*;.*$//'
}

# 取包名最后一段
last_segment() {
    case "$1" in
        *.*) printf '%s\n' "${1##*.}" ;;
        *) printf '%s\n' "$1" ;;
    esac
}

# 通用包：这些包里出现"本该有专门归属"的类，说明没有归位
is_generic_package() {
    case "$1" in
        service | impl | web | controller | support | util | utils | common | \
            config | domain | entity | model | dto | pojo) return 0 ;;
        *) return 1 ;;
    esac
}

is_in_package() {
    # $1 包名 $2 期望的子包名（如 exception）
    case "$1" in
        *."$2") return 0 ;;
        *) return 1 ;;
    esac
}

# 领域包：domain/entity 里的对象是领域模型，名字碰巧叫 *Request（比如请假单 LeaveRequest）
# 不代表它是 Web 层的请求体，不套 dto 规则
is_domain_package() {
    case "$1" in
        domain | entity | model) return 0 ;;
        *) return 1 ;;
    esac
}

for module in "${module_list[@]}"; do
    src="$module/src/main/java"
    [ -d "$src" ] || continue
    checked_modules=$((checked_modules + 1))

    hits=0
    before=$violations

    while IFS= read -r file; do
        name="$(basename "$file" .java)"
        pkg="$(read_package "$file")"

        if [ -z "$pkg" ]; then
            violate "$module" "${file#"$src"/}" "缺少 package 声明"
            hits=$((hits + 1))
            continue
        fi

        # 规则 1：异常类不能堆在通用包里（service/web/support/...），要么进 *.exception，
        # 要么待在它自己的功能包（如 lock/tenant）——后者是合理归属，不算违规
        case "$name" in
            *Exception)
                if ! is_in_package "$pkg" exception && is_generic_package "$(last_segment "$pkg")"; then
                    violate "$module" "${file#"$src"/}" "异常类应放在 exception 包（当前 ${pkg}）"
                    hits=$((hits + 1))
                fi
                ;;
        esac

        # 规则 2：请求/响应体放 dto 包（同上看守范围）
        case "$name" in
            *Request | *Response | *Dto | *DTO | *Command | *Query | *Form | *VO)
                if ! is_in_package "$pkg" dto && ! is_domain_package "$(last_segment "$pkg")" \
                    && is_generic_package "$(last_segment "$pkg")"; then
                    violate "$module" "${file#"$src"/}" "请求/响应体应放在 dto 包（当前 ${pkg}）"
                    hits=$((hits + 1))
                fi
                ;;
        esac

        # 规则 3：转换器放 converter 包（同上看守范围）
        case "$name" in
            *Converter)
                if ! is_in_package "$pkg" converter && is_generic_package "$(last_segment "$pkg")"; then
                    violate "$module" "${file#"$src"/}" "转换器应放在 converter 包（当前 ${pkg}）"
                    hits=$((hits + 1))
                fi
                ;;
        esac
    done < <(find "$src" -name '*.java' -type f | sort)

    if [ "$hits" -gt 0 ]; then
        echo "[$module] $hits 处"
        # 该模块的明细已在上面逐行输出，这里再补一行分隔
        :
    fi
    if [ "$violations" -eq "$before" ]; then
        echo "[$module] 合规"
    fi
done

echo
if [ "$violations" -eq 0 ]; then
    echo "包结构检查通过：$checked_modules 个模块无违规。"
    exit 0
fi
echo "包结构检查未通过：$checked_modules 个模块中 $violations 处违规。"
echo "按 MODULE_REVIEW.md 第 3 节第 5 步归位后重跑本脚本；只移动文件，不改行为。"
exit 1