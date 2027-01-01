#!/usr/bin/env bash
# 启动冒烟覆盖率检查：每个"能当应用跑"的模块，必须有一个明确归属。
#
# 背景（4.6.337）：`smoke-baseline.txt` 是一份手维护白名单，只有 21 个模块。
# 而全仓 67 个模块里都有 `main` 方法或 `@SpringBootApplication`——也就是说有 46 个模块
# 既没进冒烟、也没有任何地方解释"它为什么进不去"。TESTING.md 第 12 节原话是"不在名单里的
# 分三类"，把 11 个 MySQL 模块、3 个中间件模块、4 个库模块列出来，加起来 18 个；
# 剩下 28 个模块**连解释都没有**。
#
# 后果不是变红，而是**悄悄失去覆盖**：新加一个模块（或某个库模块加了 `main` 变成应用）时，
# 没人会想到去动 baseline；"打出来的 jar 起不起得来"从此无人验证，一直到发版当天手试才发现。
# 反过来说，豁免也不该靠嘴说——"要 MySQL" 这四个字既没法核对，也拦不住写错模块名。
#
# 判定四条：
#   A) 每个有 main 类 / @SpringBootApplication 的模块，必须二选一：
#      在 smoke-baseline.txt 里（承诺每次发版冒烟），或在 smoke-exempt.txt 里（写明原因）。
#   B) 两份名单不许有交集（同一条不能既承诺又豁免）。
#   C) 豁免条目必须仍然"值得豁免"：模块存在、仍然有 main 类、原因码在白名单里。
#      模块被删 / 改名 / 退回库模块后这一行必须删掉，否则将来同名模块复用时会被陈旧豁免放行。
#   D) baseline 条目必须仍然"跑得起来"：模块存在且有 main 类。变成库模块的要从名单里摘掉
#      （摘一行 = 在 MODULE_REVIEW.md 写原因，棘轮规矩不变）。
#
# 自检：根 pom 的 <module> 少于 60 个、baseline 少于 20 行、可启动模块少于 30 个，
# 一律报错——否则路径或解析规则一变，脚本会"全部通过"。
#
# 用法：
#   ./scripts/check-smoke-coverage.sh            # 报告模式，列问题
#   ./scripts/check-smoke-coverage.sh --strict    # 有问题即退出码 1
#
# 退出码：0 每个可启动模块都有归属；1 有漏管 / 矛盾 / 幽灵条目（仅 --strict）。

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import os
import re
import sys
import xml.etree.ElementTree as ET

args = sys.argv[1:]
strict = '--strict' in args

BASELINE = 'scripts/smoke-baseline.txt'
EXEMPT = 'scripts/smoke-exempt.txt'
NS = {'m': 'http://maven.apache.org/POM/4.0.0'}

# 原因码白名单：只认"缺了哪一类外部服务"。写 other / todo / 随便什么都会被判错，
# 这条是防"豁免绕过检查"——豁免必须说出一个具体的依赖。
REASONS = {
    'mysql': 'MySQL', 'postgresql': 'PostgreSQL', 'redis': 'Redis', 'mongo': 'MongoDB',
    'elasticsearch': 'Elasticsearch', 'neo4j': 'Neo4j', 'pulsar': 'Pulsar',
    'rocketmq': 'RocketMQ', 'rabbitmq': 'RabbitMQ', 'kafka': 'Kafka',
    'consul': 'Consul', 'nacos': 'Nacos', 'temporal': 'Temporal',
    'camunda': 'Camunda', 'flowable': 'Flowable',
    'slow-start': '能起但启动会很慢（在等连接超时）',
}

MAIN = re.compile(r'\bpublic\s+static\s+void\s+main\s*\(')
ANNO = '@SpringBootApplication'

problems = []
warns = []


def read_list(path):
    """返回 (条目列表 [(模块, 原因码或 None, 说明)], 原始问题)"""
    if not os.path.isfile(path):
        return None, [f'{path} 不存在']
    rows = []
    for lineno, line in enumerate(open(path, encoding='utf-8'), 1):
        line = line.rstrip('\n')
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        parts = line.split('\t')
        mod = parts[0].strip()
        code = parts[1].strip() if len(parts) > 1 else None
        why = parts[2].strip() if len(parts) > 2 else ''
        if not mod:
            continue
        rows.append((mod, code, why, lineno))
    return rows, []


def root_modules():
    root = ET.parse('pom.xml').getroot()
    return [m.text.strip() for m in root.findall('m:modules/m:module', NS) if m.text]


def find_main(mod):
    base = os.path.join(mod, 'src', 'main', 'java')
    if not os.path.isdir(base):
        return None
    for root, _dirs, files in os.walk(base):
        for f in files:
            if not f.endswith('.java'):
                continue
            p = os.path.join(root, f)
            try:
                text = open(p, encoding='utf-8', errors='ignore').read()
            except OSError:
                continue
            if MAIN.search(text) or ANNO in text:
                return p
    return None


baseline, e1 = read_list(BASELINE)
exempt, e2 = read_list(EXEMPT)
if baseline is None or exempt is None:
    print(f'✗ 名单读取失败：{"；".join(e1 + e2)}')
    sys.exit(1 if strict else 0)

mods = root_modules()
if len(mods) < 60:
    print(f'✗ 自检失败：根 pom 只解析出 {len(mods)} 个 <module>（<60），解析规则可能失效了')
    sys.exit(1)
if len(baseline) < 20:
    print(f'✗ 自检失败：smoke-baseline.txt 只有 {len(baseline)} 行（<20），可能被误删')
    sys.exit(1)

exists = {m: os.path.isdir(m) for m in mods}
runnable = {}
for m in mods:
    p = find_main(m)
    if p:
        runnable[m] = p
if len(runnable) < 30:
    print(f'✗ 自检失败：只认出 {len(runnable)} 个可启动模块（<30），main 类扫描可能失效了')
    sys.exit(1)

base_mods = [r[0] for r in baseline]
exempt_mods = [r[0] for r in exempt]

# B) 交集
dup = sorted(set(base_mods) & set(exempt_mods))
for m in dup:
    problems.append(f'{m}：既在 smoke-baseline.txt 里承诺冒烟，又出现在 smoke-exempt.txt 里——二选一')

# A) 漏管
for m in sorted(runnable):
    if m not in base_mods and m not in exempt_mods:
        problems.append(
            f'{m}：有 main 类 / @SpringBootApplication，但既不在 smoke-baseline.txt，'
            f'也不在 smoke-exempt.txt——`java -jar` 起不起得来从此无人验证')

# C) 豁免条目有效性
for m, code, why, lineno in exempt:
    if not exists.get(m, False):
        problems.append(f'{EXEMPT}:{lineno} 豁免的模块 {m} 不存在（改名或已删？）')
        continue
    if m not in runnable:
        problems.append(
            f'{EXEMPT}:{lineno} {m} 已经没有 main 类，不再是可启动应用——'
            f'这条豁免该删（否则同名模块以后会被自动放行）')
    if not code:
        problems.append(f'{EXEMPT}:{lineno} {m} 没写原因码')
    elif code not in REASONS:
        problems.append(
            f'{EXEMPT}:{lineno} {m} 的原因码「{code}」不在白名单里'
            f'（可用：{", ".join(sorted(REASONS))}）')
    if code and not why:
        warns.append(f'{EXEMPT}:{lineno} {m} 没写"实测看到什么"，只有原因码')

# D) baseline 条目有效性
for m, _code, _why, lineno in baseline:
    if not exists.get(m, False):
        problems.append(f'{BASELINE}:{lineno} 名单里的模块 {m} 不存在（改名或已删？）')
        continue
    if m not in runnable:
        problems.append(
            f'{BASELINE}:{lineno} {m} 没有 main 类，不是可启动应用——'
            f'该从名单里摘掉（摘之前先在 MODULE_REVIEW.md 写原因）')

covered = len([m for m in base_mods if m in runnable])
print(f'可启动模块 {len(runnable)} 个：冒烟 {covered} 个，豁免 {len(exempt_mods)} 个，'
      f'baseline {len(base_mods)} 行 / exempt {len(exempt_mods)} 行')

if warns:
    print(f'\n提醒 {len(warns)} 处（不算失败）：')
    for w in warns:
        print(f'  - {w}')

if problems:
    print(f'\n问题 {len(problems)} 处：')
    for p in problems:
        print(f'  - {p}')
    print('\n修法：可启动模块要么进 scripts/smoke-baseline.txt（承诺发版冒烟，'
          '前提是不依赖外部服务），要么进 scripts/smoke-exempt.txt（模块<TAB>原因码<TAB>实测症状）。')
    if strict:
        sys.exit(1)
else:
    print('✓ 每个可启动模块都有归属（冒烟或豁免+原因）')

sys.exit(0)
PY
