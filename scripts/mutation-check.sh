#!/usr/bin/env bash
# 变异测试（PIT）：回答"这些测试到底有没有断言住"。
#
# 为什么要有它：本仓库的覆盖率已经到 99.5%，但行覆盖率记的是"执行过"，不是"断言过"。
# MODULE_REVIEW 4.6.238 的实验证明过这件事——删掉一个 147 行的测试类，覆盖率仍是 100%，
# 因为另一个测试顺着同一条调用链把每一行都执行了一遍。覆盖率基线挡不住"断言被删/被写弱"。
#
# 变异测试的做法是反过来的：把字节码故意改坏（`<` 改成 `<=`、`return x` 改成 `return 0`、
# 删掉一次方法调用），然后跑测试。
#   - 测试红了 → 该变异 KILLED，说明确实有断言在管这一行
#   - 测试还绿 → SURVIVED，说明这一行"执行过但没人检查"，是真实的测试空洞
#
# 用法：
#   ./scripts/mutation-check.sh asura-cosid              # 跑一个模块
#   ./scripts/mutation-check.sh asura-cosid asura-tree   # 跑多个
#   ./scripts/mutation-check.sh --all                    # 跑 MUTATION_MODULES 白名单
#   ./scripts/mutation-check.sh --all --shard 1/3         # 只跑白名单的第 1/3 片（CI 并行用）
#   ./scripts/mutation-check.sh asura-cosid --show 10    # 多列几条存活变异
#
# 选项：
#   --threshold N   低于 N% 判失败（默认 80）
#   --threads N     并行 minion 数（默认 CPU 核数的一半，至少 2）
#   --show N        每个模块打印前 N 条存活变异（默认 5，0 表示不打印）
#   --keep-going    某个模块失败后继续跑下一个（默认遇到失败就停）
#   --write-baseline 把本次得分写进 scripts/mutation-baseline.txt（棘轮：只许升不许降）
#   --no-baseline    不读基线，只看 --threshold
#   --shard i/n      只跑第 i 片（共 n 片），按白名单顺序轮转分配
#
# 退出码：0 全部达标；1 有模块低于阈值或构建失败；2 用法/环境错误。
#
# 只适合跑"纯单测"模块：PIT 会把每个变异都重跑一遍测试，有 Spring 上下文启动的模块一分钟起步。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

# 白名单：无 Spring 上下文启动、单测毫秒级、且有真实断言的模块。
# 加新模块前先单独跑一次看耗时，超过 2 分钟的不进。
MUTATION_MODULES=(
  asura-ai
  asura-ai-alibaba
  asura-arthas
  asura-async
  asura-auto-configuration
  asura-basic
  asura-batch
  asura-caffeine
  asura-camunda
  asura-code-executor
  asura-common
  asura-completablefuture
  asura-configuration-processor
  asura-cosid
  asura-custom-starter
  asura-custom-starter-test
  asura-database-samples
  asura-ddd-structure
  asura-disruptor
  asura-elasticsearch
  asura-fastexcel
  asura-flaw
  asura-flowable
  asura-graphql
  asura-guava
  asura-hazelcast
  asura-http-client
  asura-hutool
  asura-i18n
  asura-jackson
  asura-jwt
  asura-kafka
  asura-knife4j
  asura-liteflow
  asura-log
  asura-logstash
  asura-modulith-structure
  asura-mongodb
  asura-monitor
  asura-multi-datasource-transaction
  asura-mybatis-plus
  asura-mybatis-plus-druid-dynamic-datasource
  asura-mybatis-plus-druid-multi-datasource
  asura-mybatis-plus-sharding-jdbc
  asura-neo4j
  asura-netty
  asura-postgresql
  asura-pulsar
  asura-rabbitmq
  asura-redis
  asura-redis-jedis
  asura-redis-reactive
  asura-redisson
  asura-redisson-interface
  asura-resilience
  asura-restful
  asura-rocketmq
  asura-schedule
  asura-security
  asura-shardingsphere
  asura-skywalking
  asura-sse
  asura-ssl
  asura-statemachine
  asura-temporal
  asura-tree
  asura-webflux
)

THRESHOLD=80
SHOW=5
THREADS=""
KEEP_GOING=0
WRITE_BASELINE=0
NO_BASELINE=0
SHARD_I=0
SHARD_N=0
MODULES=()

while [ $# -gt 0 ]; do
  case "$1" in
    --all) MODULES+=("${MUTATION_MODULES[@]}"); shift ;;
    --threshold) THRESHOLD="${2:-80}"; shift 2 ;;
    --threads) THREADS="${2:-}"; shift 2 ;;
    --show) SHOW="${2:-5}"; shift 2 ;;
    --keep-going) KEEP_GOING=1; shift ;;
    --write-baseline) WRITE_BASELINE=1; shift ;;
    --no-baseline) NO_BASELINE=1; shift ;;
    --shard)
      SHARD_SPEC="${2:-}"
      SHARD_I="${SHARD_SPEC%%/*}"
      SHARD_N="${SHARD_SPEC##*/}"
      if ! [[ "$SHARD_I" =~ ^[0-9]+$ && "$SHARD_N" =~ ^[0-9]+$ ]] \
         || [ "$SHARD_N" -lt 1 ] || [ "$SHARD_I" -lt 1 ] || [ "$SHARD_I" -gt "$SHARD_N" ]; then
        echo "用法：--shard i/n（1 <= i <= n）" >&2
        exit 2
      fi
      shift 2 ;;
    -h|--help) sed -n '2,28p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "未知选项：$1（--help 看用法）" >&2; exit 2 ;;
    *) MODULES+=("$1"); shift ;;
  esac
done

if [ ${#MODULES[@]} -eq 0 ]; then
  echo "用法：./scripts/mutation-check.sh <模块>... | --all   （--help 看全部选项）" >&2
  exit 2
fi

# 分片：按白名单顺序轮转（第 1 片拿 1/4/7…），比连续切片更均衡——
# 单个模块的耗时从 3 秒到 40 秒不等，连续切会让某一片明显更重。
if [ "$SHARD_N" -gt 0 ]; then
  SHARDED=()
  idx=0
  for MOD in "${MODULES[@]}"; do
    if [ $(( idx % SHARD_N )) -eq $(( SHARD_I - 1 )) ]; then
      SHARDED+=("$MOD")
    fi
    idx=$(( idx + 1 ))
  done
  MODULES=("${SHARDED[@]}")
  echo "分片 ${SHARD_I}/${SHARD_N}：分到 ${#MODULES[@]} 个模块"
fi

if [ -z "$THREADS" ]; then
  CORES=$(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || echo 4)
  THREADS=$(( CORES / 2 ))
  [ "$THREADS" -lt 2 ] && THREADS=2
fi

BASELINE="scripts/mutation-baseline.txt"
EQUIVALENTS="scripts/mutation-equivalents.txt"

baseline_of() {
  [ -f "$BASELINE" ] || return 0
  awk -F'\t' -v m="$1" '$1 == m {print $2; exit}' "$BASELINE"
}

MVN="${MVN:-mvn}"
command -v "$MVN" >/dev/null 2>&1 || { echo "找不到 mvn，先 export PATH 指到 Maven 目录" >&2; exit 2; }

# 本地默认离线（依赖都在 ~/.m2，省掉每次查远端）；CI 的 runner 是空仓库，离线会直接
# ProjectBuildingException 退出，所以 CI 里显式清空这个变量：
#   MAVEN_OFFLINE= ./scripts/mutation-check.sh --all
MAVEN_OFFLINE="${MAVEN_OFFLINE--o}"

echo "阈值 ${THRESHOLD}%　并行 ${THREADS}　模块 ${#MODULES[@]} 个"
echo

FAILED=0
SUMMARY=()
NEWROWS=()

for MOD in "${MODULES[@]}"; do
  if [ ! -d "$MOD/src/main/java" ]; then
    echo "✗ ${MOD}：没有 src/main/java，跳过"
    FAILED=1
    [ "$KEEP_GOING" -eq 1 ] || break
    continue
  fi

  # 目标包 = 源码目录的公共前缀（org/asura/cosid → org.asura.cosid）。
  # 不写死包名：这个仓库 75 个模块的包名并不统一（org.asura.okhttp / org.asura.cosid / org.asura.tree）。
  PKG=$(python3 - "$MOD" <<'PY'
import os, sys
root = os.path.join(sys.argv[1], 'src', 'main', 'java')
dirs = []
for base, _, files in os.walk(root):
    if any(f.endswith('.java') for f in files):
        dirs.append(os.path.relpath(base, root).split(os.sep))
if not dirs:
    sys.exit(0)
prefix = os.path.commonprefix(dirs)
print('.'.join(prefix) if prefix else '')
PY
)
  if [ -z "$PKG" ]; then
    echo "✗ ${MOD}：推断不出根包，跳过"
    FAILED=1
    [ "$KEEP_GOING" -eq 1 ] || break
    continue
  fi

  echo "▶ ${MOD}（${PKG}.*）"
  # 必须先 test-compile：直接调 mutationCoverage goal 不会触发测试编译，
  # 结果就是"用上一版的测试类跑新代码"，补了测试也看不到分涨（这个坑实测踩过）。
  LOG="/tmp/mutation-$MOD.log"
  # PIT 自身崩掉（minion 被 OOM 杀掉、minion 不退、插件异常）跟"分数不达标"是两件事：
  # 前者重试一次是有意义的，后者重试一万次也一样。只在崩溃时重试，并且降到 1 线程——
  # runner 只有 2-4 核，4 个 minion 各起一个 Spring 上下文时最先炸的是内存。
  # （asura-netty 在 run 51876417650 的日志就是这么断在半路的：最后一行还停在 minion 启动。）
  PIT_THREADS="$THREADS"
  PIT_RETRY=0
  # PIT 把变异体跑挂也有"软"的一种：mvn 仍然退出 0，但个别变异体状态是 MEMORY_ERROR（minion 分到的堆不够）。
  # 它既不是 KILLED 也不是 SURVIVED，会凭空把分数拉低 0.3 个点，看起来像"断言退步"——4.6.319 实测：
  # 同一份代码连跑三次 349/348/348，只有 MEMORY_ERROR 的条数在变。所以这里单独认它，并降线程重跑一次。
  run_pit() {
    "$MVN" -B -ntp $MAVEN_OFFLINE -pl "$MOD" test-compile \
          org.pitest:pitest-maven:mutationCoverage \
          -DtargetClasses="${PKG}.*" \
          -DtargetTests="${PKG}.*Test" \
          -Dthreads="$PIT_THREADS" > "$LOG" 2>&1
  }
  while :; do
    if run_pit; then
      break
    fi
    if [ "$PIT_RETRY" -eq 0 ] && grep -qE "PluginExecutionException|MINION|Killed|OutOfMemory|did not pass without mutation" "$LOG"; then
      PIT_RETRY=1
      PIT_THREADS=1
      echo "  ⚠ PIT 自身失败（非分数问题），降到 1 线程重试一次：$LOG"
      continue
    fi
    echo "  ✗ 构建或分析失败，日志：$LOG"
    tail -15 "$LOG" | sed 's/^/    /'
    FAILED=1
    [ "$KEEP_GOING" -eq 1 ] && continue 2 || break 2
  done

  XML="$MOD/target/pit-reports/mutations.xml"
  if [ ! -f "$XML" ]; then
    echo "  ✗ 没找到 $XML"
    FAILED=1
    [ "$KEEP_GOING" -eq 1 ] && continue || break
  fi

  # 口径与 PIT 的 "Test strength" 一致：分母去掉 NO_COVERAGE——"代码没被测到"是覆盖率的问题，
  # "测到了却没断言住"才是变异测试的问题，分开算才看得清各自该修什么。
  refresh_stats() {
  STATS=$(python3 - "$XML" "$SHOW" <<'PY'
import sys
import xml.etree.ElementTree as ET

xml, show = sys.argv[1], int(sys.argv[2])
root = ET.parse(xml).getroot()

buckets = {}
survivors = []
for m in root.findall('mutation'):
    status = m.get('status')
    buckets[status] = buckets.get(status, 0) + 1
    if status == 'SURVIVED':
        survivors.append(m)

killed = buckets.get('KILLED', 0) + buckets.get('TIMED_OUT', 0)
covered = sum(v for k, v in buckets.items() if k not in ('NO_COVERAGE', 'NON_VIABLE'))
total = sum(v for k, v in buckets.items() if k != 'NON_VIABLE')
score = (100.0 * killed / covered) if covered else 0.0

memerr = buckets.get('MEMORY_ERROR', 0) + buckets.get('RUN_ERROR', 0)
print(f'{score:.1f} {killed} {total} {buckets.get("SURVIVED", 0)} {buckets.get("NO_COVERAGE", 0)} {memerr} {covered}')
# 全部存活变异的位置清单（不截断），供调用方与等价变异登记表逐条比对；
# 上面的明细受 --show 限制，只用于人看。
for m in survivors:
    cls = (m.findtext('mutatedClass') or '?').split('.')[-1]
    method = m.findtext('mutatedMethod') or '?'
    print(f'__SURV__{cls}.{method}:{m.findtext("lineNumber") or "?"}')
for m in survivors[:show]:
    line = m.findtext('lineNumber') or '?'
    cls = (m.findtext('mutatedClass') or '?').split('.')[-1]
    method = m.findtext('mutatedMethod') or '?'
    desc = m.findtext('description') or ''
    mutator = (m.findtext('mutator') or '').rsplit('.', 1)[-1]
    print(f'    {cls}.{method}:{line}　{mutator}　{desc}')
PY
)
  FIRST=$(printf '%s\n' "$STATS" | head -1)
  read -r SCORE KILLED TOTAL SURVIVED NOCOV MEMERR CV <<< "$FIRST"
  }
  refresh_stats

  # minion 内存不足导致的 MEMORY_ERROR 不是"断言弱"，降 1 线程重跑一次；仍降不下来才算真问题。
  if [ "${MEMERR:-0}" -gt 0 ] && [ "$PIT_THREADS" -gt 1 ]; then
    echo "  ⚠ ${MEMERR} 个变异体因 minion 内存不足（MEMORY_ERROR）没跑完，降 1 线程重跑一次"
    PIT_THREADS=1
    if run_pit; then
      refresh_stats
    else
      echo "  ✗ 降线程重跑失败，日志：$LOG"
      FAILED=1
      [ "$KEEP_GOING" -eq 1 ] && continue || break
    fi
  fi
  if [ "${MEMERR:-0}" -gt 0 ]; then
    echo "  ⚠ 单线程下仍有 ${MEMERR} 个变异体内存不足，得分按已跑完的算，这部分不是断言问题"
  fi

  if [ "${TOTAL:-0}" = "0" ]; then
    echo "  ✗ 没有产生任何变异（targetClasses 可能没匹配到）"
    FAILED=1
    [ "$KEEP_GOING" -eq 1 ] && continue || break
  fi

  # 等价变异：登记在 mutation-equivalents.txt 的存活变异是「删掉这行调用也改不了程序行为」
  # （逐条写明了理由），不属于「执行过但没人检查」。判定时按已杀死计入分子、分母不变，
  # 所以换口径只会让分数持平或升高，历史基线仍可比。
  EQ_HIT=0
  EQ_LISTED=0
  if [ -f "$EQUIVALENTS" ]; then
    EQ_LISTED=$(awk -F'\t' -v m="$MOD" '$1 == m {n++} END{print n+0}' "$EQUIVALENTS")
    if [ "$EQ_LISTED" -gt 0 ]; then
      while IFS= read -r SP; do
        [ -z "$SP" ] && continue
        if awk -F'\t' -v m="$MOD" -v p="$SP" '$1 == m && $2 == p {f=1} END{exit !f}' "$EQUIVALENTS"; then
          EQ_HIT=$((EQ_HIT + 1))
        fi
      done < <(printf '%s\n' "$STATS" | sed -n 's/^__SURV__//p')
    fi
  fi
  JUDGE_SCORE="$SCORE"
  if [ "$EQ_HIT" -gt 0 ] && [ "${CV:-0}" -gt 0 ]; then
    JUDGE_SCORE=$(awk -v k="$((KILLED + EQ_HIT))" -v c="$CV" 'BEGIN{printf "%.1f", 100.0 * k / c}')
  fi

  VERDICT="PASS"
  if awk -v s="$JUDGE_SCORE" -v t="$THRESHOLD" 'BEGIN{exit !(s+0 < t+0)}'; then
    VERDICT="FAIL"
    FAILED=1
  fi

  # 棘轮：与上次记录比，跌过 0.1 个点也算退步。阈值 80% 是"及格线"，基线才是"别往回走"。
  BASE=""
  if [ "$NO_BASELINE" -eq 0 ]; then
    BASE=$(baseline_of "$MOD")
    if [ -n "$BASE" ] && awk -v s="$JUDGE_SCORE" -v b="$BASE" 'BEGIN{exit !(s+0 < b+0 - 0.1)}'; then
      VERDICT="FAIL"
      FAILED=1
      echo "  基线 ${BASE}% → 本次 ${JUDGE_SCORE}%，比上次低"
    fi
  fi

  NEWROWS+=("${MOD}	${JUDGE_SCORE}	${TOTAL}")
  SUMMARY+=("$(printf '%-26s %6s%%　killed %s/%s　存活 %s　%s' "$MOD" "$JUDGE_SCORE" "$KILLED" "$TOTAL" "$SURVIVED" "$VERDICT")")
  echo "  变异得分 ${SCORE}%　killed ${KILLED}/${TOTAL}　存活 ${SURVIVED}　未测到 ${NOCOV}　${VERDICT}"
  if [ "$EQ_HIT" -gt 0 ]; then
    echo "  其中 ${EQ_HIT} 条存活已登记为等价变异，按已杀死计入：达标口径 ${JUDGE_SCORE}%"
  fi
  [ "$SHOW" -gt 0 ] && printf '%s\n' "$STATS" | tail -n +2 | grep -v '^__SURV__'
  if [ "$EQ_LISTED" -gt 0 ] && [ "$EQ_HIT" -lt "$EQ_LISTED" ]; then
    echo "  ⚠ ${EQUIVALENTS} 给本模块登记了 ${EQ_LISTED} 条，本次只匹配到 ${EQ_HIT} 条（其余这次没被判存活：可能已被补测试杀掉，或代码变了位置）"
  fi
  if [ "$SURVIVED" -gt 0 ]; then
    echo "  （存活 ${SURVIVED} 条：${EQ_HIT} 条是登记过的等价变异，另外 $((SURVIVED - EQ_HIT)) 条才是真要补断言的行）"
  fi
  grep -oE 'Total  : [0-9]+ seconds' "$LOG" | tail -1 | sed 's/^/  /'
  echo

  [ "$VERDICT" = "FAIL" ] && [ "$KEEP_GOING" -eq 0 ] && break
done

if [ "$WRITE_BASELINE" -eq 1 ] && [ ${#NEWROWS[@]} -gt 0 ]; then
  python3 - "$BASELINE" "${NEWROWS[@]}" <<'PY2'
import sys

path, *new_rows = sys.argv[1:]
rows = {}
if __import__('os').path.isfile(path):
    for line in open(path, encoding='utf-8'):
        line = line.rstrip('\n')
        if not line or line.startswith('#'):
            continue
        parts = line.split('\t')
        if len(parts) >= 2:
            rows[parts[0]] = parts
for row in new_rows:
    parts = row.split('\t')
    rows[parts[0]] = parts

header = [
    '# 模块级变异测试基线（棘轮）：得分只许升不许降。',
    '# 口径：killed / (全部变异 - NO_COVERAGE)，与 PIT 的 "Test strength" 一致。',
    '#   与 coverage-baseline.txt 分工不同：覆盖率管"这行被执行过"，变异测试管"这行被断言住"。',
    '#   100% 覆盖率 + 60% 变异得分完全可能，那就是"测试跑了代码但没检查结果"。',
    '# 杀不掉的等价变异登记在 scripts/mutation-equivalents.txt（逐条写明理由），不影响本文件。',
    '# 格式：模块<TAB>得分<TAB>变异数',
    '# 检查：./scripts/mutation-check.sh --all',
    '# 写基线：./scripts/mutation-check.sh --all --write-baseline',
]
with open(path, 'w', encoding='utf-8') as f:
    f.write('\n'.join(header) + '\n')
    for mod in sorted(rows):
        f.write('\t'.join(rows[mod]) + '\n')
print(f'✓ 已写入基线 {path}（{len(rows)} 个模块）')
PY2
fi

echo "================ 结论 ================"
for line in "${SUMMARY[@]}"; do echo "  $line"; done
if [ "$FAILED" -eq 0 ]; then
  echo "✓ 全部达标（阈值 ${THRESHOLD}%）"
  exit 0
fi
echo "✗ 有模块未达标。上面的存活变异就是「执行过但没人检查」的行，按位置补断言。"
exit 1