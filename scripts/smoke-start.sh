#!/usr/bin/env bash
# 打包之后到底能不能起来：对 baseline 里的模块真起一次 `java -jar`，等到 "Started ... in N seconds"，
# 再确认进程还活着，然后关掉。
#
# 为什么需要它：单测与 IT 跑的都是 **test classpath**（`target/classes` + 依赖树），
# `spring-boot-maven-plugin` 的 repackage、`Main-Class`、`Start-Class`、嵌套 jar 的类加载、
# 打进 jar 的 `application.yml`，这些东西只有 `java -jar` 才会真的被走到。
# 在此之前，仓库里没有任何一个检查点碰过产物本身——"测试全绿、jar 起不来"是空门。
#
# 它不替代 IT：IT 验行为，这里只验"起得来、不秒退"。所以判据只有两条——
#   ① 日志里出现 `Started <...> in <N> seconds`（超时 90s）；
#   ② 起来之后再等 2 秒，进程还活着（抓 "Started 之后立刻挂"的那种）。
#
# 能进 baseline 的模块必须 **不依赖外部服务**：本机没起 MySQL/Redis/Kafka/Nacos/Consul 也得能起来。
# 需要外部服务的模块不进 baseline（清单与原因见 TESTING.md 第 12 节），
# 想单独试某个模块就直接把模块名当参数传进去。
#
# 用法：
#   ./scripts/smoke-start.sh                 # 跑 baseline 里的全部模块
#   ./scripts/smoke-start.sh asura-restful   # 只跑指定模块（不在 baseline 也行）
#   ./scripts/smoke-start.sh --list          # 打印 baseline
#   ./scripts/smoke-start.sh --timeout 120   # 改启动超时（秒，默认 90）
#   ./scripts/smoke-start.sh --keep-log      # 保留 /tmp/asura-smoke-<模块>.log（默认也保留，便于排查）
#
# 退出码：0 全部起来；1 有模块没起来；2 用法错误或 baseline 缺失。
#
# 前置：先有 jar。没构建过就先 `mvn -B -ntp -pl <模块> -am -DskipTests install`。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

BASELINE="scripts/smoke-baseline.txt"
TIMEOUT=90
LIST_ONLY=0
MODULES=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --list) LIST_ONLY=1; shift ;;
    --timeout)
      [[ $# -ge 2 ]] || { echo "--timeout 需要参数" >&2; exit 2; }
      TIMEOUT="$2"; shift 2 ;;
    -h | --help) sed -n '2,30p' "${BASH_SOURCE[0]}"; exit 0 ;;
    -*) echo "未知参数：$1" >&2; exit 2 ;;
    *) MODULES+=("$1"); shift ;;
  esac
done

[[ -f "$BASELINE" ]] || { echo "缺 $BASELINE" >&2; exit 2; }
mapfile -t BASELINE_MODULES < <(grep -vE '^\s*(#|$)' "$BASELINE" | awk '{print $1}')
(( ${#BASELINE_MODULES[@]} > 0 )) || { echo "$BASELINE 是空的" >&2; exit 2; }

if (( LIST_ONLY == 1 )); then
  printf '%s\n' "${BASELINE_MODULES[@]}"
  exit 0
fi
(( ${#MODULES[@]} > 0 )) || MODULES=("${BASELINE_MODULES[@]}")

command -v java >/dev/null || { echo "没有 java" >&2; exit 2; }

# 版本从根 pom 取，冒烟只认这个版本的 jar
VERSION="$(grep -A4 '<artifactId>asura-boot</artifactId>' pom.xml | grep -m1 -oE '<version>[^<]+' | sed 's/<version>//')"
[[ -n "$VERSION" ]] || { echo "读不出根 pom 的 version" >&2; exit 2; }

pick_jar() {
  local m="$1" j
  # 只认"当前版本"的 jar，不取最新的那个：各模块的 target 里都躺着 1.3.0 起历次版本的 jar，
  # 按 mtime 挑会挑到上次构建留下的旧产物，于是"冒烟通过"通过的是一个早就不存在的版本。
  #
  # 两个候选：默认的 $m-$VERSION.jar，和配了 <classifier>exec</classifier> 的模块产出的
  # $m-$VERSION-exec.jar（asura-auto-configuration 就是这种：主 jar 是纯库，fat jar 在后面）。
  # 取第一个真的带 Main-Class 的；都不带就说明它不是可启动应用。
  for j in "$m/target/$m-$VERSION.jar" "$m/target/$m-$VERSION-exec.jar"; do
    [[ -f "$j" ]] || continue
    if unzip -p "$j" META-INF/MANIFEST.MF 2>/dev/null | grep -q '^Main-Class:'; then
      printf '%s' "$j"
      return 0
    fi
  done
  return 1
}

# 只认这几种"起不来"的证据，别的行一律当噪音
fail_reason() {
  local log="$1"
  if grep -q 'no main manifest attribute' "$log" 2>/dev/null; then
    printf 'jar 里没有 Main-Class（这是库模块，不该进 baseline）'
  elif grep -q 'APPLICATION FAILED TO START' "$log" 2>/dev/null; then
    printf 'Spring 拒绝启动：%s' "$(grep -A3 'Description:' "$log" | tail -2 | tr -s ' \n' ' ' | cut -c1-90)"
  else
    printf '%s' "$(grep -m1 -E 'Caused by: |Error starting ApplicationContext|Exception:' "$log" \
                   | tr -s ' ' | cut -c1-90)"
  fi
}

echo "启动冒烟：${#MODULES[@]} 个模块，单个超时 ${TIMEOUT}s　Java $(java -version 2>&1 | head -1 | sed 's/.*"\(.*\)".*/\1/')　版本 $VERSION"
echo

PASS=0
FAILN=0
FAILED_LIST=()

for m in "${MODULES[@]}"; do
  jar="$(pick_jar "$m")"
  if [[ -z "$jar" ]]; then
    if [[ -f "$m/target/$m-$VERSION.jar" ]]; then
      printf '  SKIP   %-45s jar 里没有 Main-Class，是库模块不是应用（不该进 baseline）\n' "$m"
      FAILN=$((FAILN + 1))
      FAILED_LIST+=("$m(库模块，没有 Main-Class)")
    else
      printf '  NOJAR  %-45s 没有 %s/target/%s-%s.jar，先 mvn -B -ntp -pl %s -am -DskipTests install\n' \
        "$m" "$m" "$m" "$VERSION" "$m"
      FAILN=$((FAILN + 1))
      FAILED_LIST+=("$m(没有当前版本的 jar)")
    fi
    continue
  fi
  log="/tmp/asura-smoke-$m.log"

  # 端口用 0：让内核分配。基线里 40 多个应用各有固定端口，冒烟时撞端口是噪音不是缺陷。
  java -jar "$jar" --server.port=0 --spring.main.banner-mode=off > "$log" 2>&1 &
  pid=$!

  started=0
  elapsed=0
  while (( elapsed < TIMEOUT )); do
    sleep 1
    elapsed=$((elapsed + 1))
    if grep -qE 'Started .* in [0-9.]+ seconds' "$log"; then started=1; break; fi
    if grep -qE 'APPLICATION FAILED TO START|Application run failed|no main manifest attribute' "$log"; then break; fi
    kill -0 "$pid" 2>/dev/null || break
  done

  alive_after=1
  if (( started == 1 )); then
    sleep 2
    kill -0 "$pid" 2>/dev/null || alive_after=0
  fi

  kill "$pid" 2>/dev/null
  for _ in 1 2 3 4 5 6 7 8 9 10; do kill -0 "$pid" 2>/dev/null || break; sleep 1; done
  kill -9 "$pid" 2>/dev/null
  wait "$pid" 2>/dev/null

  if (( started == 1 && alive_after == 1 )); then
    secs="$(grep -oE 'Started .* in [0-9.]+ seconds' "$log" | head -1 | grep -oE '[0-9.]+ seconds' | awk '{print $1}')"
    printf '  PASS   %-45s %ss 内起来，起来后仍存活\n' "$m" "${secs:-?}"
    PASS=$((PASS + 1))
  elif (( started == 1 )); then
    printf '  FAIL   %-45s 起来了但 2 秒内退出（日志 %s）\n' "$m" "$log"
    FAILN=$((FAILN + 1)); FAILED_LIST+=("$m(起来后退出)")
  else
    printf '  FAIL   %-45s %s\n' "$m" "$(fail_reason "$log")"
    FAILN=$((FAILN + 1)); FAILED_LIST+=("$m(没起来)")
  fi
done

echo
echo "=============================================================="
if (( FAILN == 0 )); then
  echo "✓ ${PASS} 个模块全部起得来（日志留在 /tmp/asura-smoke-<模块>.log）"
  exit 0
fi
echo "PASS ${PASS} / FAIL ${FAILN}：${FAILED_LIST[*]}"
echo "日志在 /tmp/asura-smoke-<模块>.log；只看是不是自己这次的锅，先 grep 'Caused by' 那一行"
exit 1
