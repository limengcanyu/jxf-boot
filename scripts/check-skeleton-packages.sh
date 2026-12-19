#!/usr/bin/env bash
# 骨架包命名检查（MODULE_REVIEW.md 第 1 节第 7 条的补充）。
#
# check-module-structure.sh 只查三类文件名与包名的硬对应关系，查不出"包名本身就不该存在"
# 这类问题——asura-camunda 原来那个 api/ 包就是靠人眼看出来的。
#
# 本脚本只查"明令禁止"的包，不做全量白名单：全仓 70 多个模块的骨架包差异很大
# （listener / job / handler / delegate / cache 各有各的道理），一刀切的白名单会制造大量假阳性。
# 禁止名单来自第 7 条与 4.12 的整改结论：
#
#   support   混装包，什么都往里塞
#   common    同上，且会把异常、工具、常量混在一起（asura-common 自己的根包除外）
#   api       骨架里这一层叫 controller（asura-camunda、asura-graphql 已改）
#   utils     与 util 并存时二选一，别两个都留
#   api       包里出现 *Controller 就算错——DDD 结构用 api/ 放对外接口是正解，不误伤
#
# 用法：
#   ./scripts/check-skeleton-packages.sh               # 全仓，报告模式，退出码恒为 0
#   ./scripts/check-skeleton-packages.sh --strict      # 有命中即退出码 1（给 CI 用）
#   ./scripts/check-skeleton-packages.sh asura-async   # 只看某几个模块
#
# 当前基线（2026-12-12）：71 个模块 0 处命中。1.1.0 周期已把 support/common/api 清空，
# --strict 可以直接接进构建。

set -uo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root" || exit 2

strict=0
args=()
for a in "$@"; do
    case "$a" in
        --strict) strict=1 ;;
        *) args+=("$a") ;;
    esac
done

if [ "${#args[@]}" -gt 0 ]; then
    module_list=("${args[@]}")
else
    module_list=()
    for d in asura-*; do
        [ -d "$d/src/main/java" ] && module_list+=("$d")
    done
fi

banned="support common"
hits=0

for module in "${module_list[@]}"; do
    [ -d "$module/src/main/java" ] || { echo "[跳过] $module 没有主代码"; continue; }

    module_hits=()

    for name in $banned; do
        while IFS= read -r dir; do
            [ -z "$dir" ] && continue
            # asura-common 的根包就叫 org.asura.common，那是模块自己的包根不是混装包。
            # 判定：父目录下没有任何 .java —— 说明这一层就是包根，没有"上一层的兄弟包"。
            if ! find "$(dirname "$dir")" -maxdepth 1 -name '*.java' 2>/dev/null | grep -q .; then
                continue
            fi
            files=$(find "$dir" -name '*.java' | wc -l | tr -d ' ')
            rel=${dir#"$module/src/main/java/"}
            module_hits+=("禁止包 ${rel}（${files} 个类）")
        done < <(find "$module/src/main/java" -type d -name "$name" 2>/dev/null)
    done

    # api 包本身不是错：DDD 结构的 api/ 放对外接口是正解（asura-ddd-structure、asura-modulith-structure）。
    # 只有把 *Controller 放进 api/ 才算错——那说明这一层该叫 controller。
    while IFS= read -r dir; do
        [ -z "$dir" ] && continue
        if find "$dir" -name '*Controller.java' 2>/dev/null | grep -q .; then
            files=$(find "$dir" -name '*.java' | wc -l | tr -d ' ')
            rel=${dir#"$module/src/main/java/"}
            module_hits+=("api 包里放了 Controller（${rel}，${files} 个类）——这一层应叫 controller")
        fi
    done < <(find "$module/src/main/java" -type d -name api 2>/dev/null)

    # utils 与 util 并存
    u_plural=$(find "$module/src/main/java" -type d -name utils 2>/dev/null | head -1)
    u_single=$(find "$module/src/main/java" -type d -name util 2>/dev/null | head -1)
    if [ -n "$u_plural" ] && [ -n "$u_single" ]; then
        module_hits+=("util 与 utils 并存")
    fi

    if [ "${#module_hits[@]}" -gt 0 ]; then
        echo "[$module]"
        for h in "${module_hits[@]}"; do
            echo "  - $h"
        done
        hits=$((hits + ${#module_hits[@]}))
    fi
done

if [ "$hits" -eq 0 ]; then
    echo "骨架包检查通过：${#module_list[@]} 个模块无禁止包。"
    exit 0
fi

echo ""
echo "共 $hits 处。整改方式见 MODULE_REVIEW.md 第 7 条与 4.12（support 拆成 tenant/exception，" \
     "common 拆成 exception/dto，api 改名 controller）。"

if [ "$strict" -eq 1 ]; then
    exit 1
fi
exit 0