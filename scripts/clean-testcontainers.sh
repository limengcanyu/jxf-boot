#!/usr/bin/env bash
# 清干净 Testcontainers 留下的东西：带卷删容器 + 清孤儿匿名卷。
#
# 为什么要有这个脚本（4.6.293 的代价）：
#   之前收尾一律 `docker rm -f`，而 Testcontainers 的容器挂的是**匿名卷**——只删容器不删卷，
#   每跑一轮 IT 就漏一批。攒到 190 个卷 / 24.52G 时，Docker 虚拟盘被写满，MySQL 起不来，
#   报的是 `posix_fallocate(): ... error 28`（= No space left on device），
#   看起来像数据库/测试问题，实际是磁盘问题，一次发版闸门就这样白跑 10 分钟。
#   改成 `rm -fv` 之后能带走大部分，但"容器没起来就失败"的那些轮次仍会留下悬空卷，
#   所以收尾要单独扫一次。
#
# 安全边界（用户明确要求，绝不越界）：
#   - 容器：只认 label=org.testcontainers=true，`asura-mysql` / `yc-*` / `yichen-*` 一律不碰；
#   - 卷：只清**匿名**卷——名字是 64 位十六进制（Docker 自动生成的形态）且当前没有任何容器在用
#     （`dangling=true`）。具名卷即使悬空也不动，因为它们可能是用户自己的数据卷。
#
# 用法：
#   ./scripts/clean-testcontainers.sh             # 清，并报告清了什么
#   ./scripts/clean-testcontainers.sh --dry-run    # 只看会清多少，不动手
#   ./scripts/clean-testcontainers.sh --quiet      # 只输出一行摘要（给别的脚本调用）
#
# 退出码：0 成功（哪怕本来就干净）；2 参数错误。

set -uo pipefail

DRY_RUN=0
QUIET=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --quiet) QUIET=1 ;;
    -h|--help) sed -n '2,22p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "未知参数：${arg}（--help 看用法）" >&2; exit 2 ;;
  esac
done

say() {
  [ "$QUIET" -eq 1 ] || echo "$@"
}

command -v docker >/dev/null 2>&1 || { say "没装 docker，跳过"; exit 0; }
docker info >/dev/null 2>&1 || { say "Docker 没在跑，跳过"; exit 0; }

# 1) 容器：只认 label。`-fv` 连它挂的卷一起删。
CONTAINERS=$(docker ps -aq --filter "label=org.testcontainers=true" 2>/dev/null)
CONTAINER_COUNT=$(printf '%s' "$CONTAINERS" | grep -c . || true)

# 2) 孤儿匿名卷：dangling 且名字是 64 位十六进制。
ORPHANS=$(docker volume ls -qf dangling=true 2>/dev/null | grep -E '^[0-9a-f]{64}$' || true)
ORPHAN_COUNT=$(printf '%s' "$ORPHANS" | grep -c . || true)

if [ "${CONTAINER_COUNT:-0}" -eq 0 ] && [ "${ORPHAN_COUNT:-0}" -eq 0 ]; then
  say "干净：没有测试容器，也没有孤儿匿名卷"
  [ "$QUIET" -eq 1 ] && echo "容器 0，卷 0"
  exit 0
fi

if [ "$DRY_RUN" -eq 1 ]; then
  say "会清 ${CONTAINER_COUNT} 个测试容器、${ORPHAN_COUNT} 个孤儿匿名卷（--dry-run，不动手）"
  [ "$QUIET" -eq 1 ] && echo "容器 ${CONTAINER_COUNT}，卷 ${ORPHAN_COUNT}"
  exit 0
fi

if [ "${CONTAINER_COUNT:-0}" -gt 0 ]; then
  # shellcheck disable=SC2086  # 故意按空白切分，一次传给 docker
  docker rm -fv $CONTAINERS >/dev/null 2>&1
fi

if [ "${ORPHAN_COUNT:-0}" -gt 0 ]; then
  # shellcheck disable=SC2086
  docker volume rm $ORPHANS >/dev/null 2>&1
fi

# 复查：容器必须为 0；卷允许有残留（可能被别的进程刚起容器占上了）。
LEFT_CONTAINERS=$(docker ps -aq --filter "label=org.testcontainers=true" 2>/dev/null | grep -c . || true)
LEFT_VOLUMES=$(docker volume ls -qf dangling=true 2>/dev/null | grep -cE '^[0-9a-f]{64}$' || true)

say "已清 ${CONTAINER_COUNT} 个测试容器、${ORPHAN_COUNT} 个孤儿匿名卷"
say "残留：容器 ${LEFT_CONTAINERS}，孤儿匿名卷 ${LEFT_VOLUMES}"
[ "$QUIET" -eq 1 ] && echo "容器 ${CONTAINER_COUNT}，卷 ${ORPHAN_COUNT}"

exit 0