#!/usr/bin/env bash
# 配置键消费检查：yml 里写的 `asura.*` 键，main 代码里必须真的有人读它。
#
# 背景：Spring Boot 对 `@ConfigurationProperties` 的**未知键默认是忽略**的，
# 只有显式 `ignoreUnknownFields = false` 才会在启动时报错。于是把
# `asura.lock.lease-time-seconds` 写成 `asura.lock.lease-time-second`，
# 应用照常启动、测试照常全绿、配置永远不生效——读者改了 yml 却看不到任何变化，
# 只能靠"感觉不对"去怀疑。这类问题没有任何编译期/测试期信号。
#
# 判定：对每个 `asura.*` 键（只查本仓库自己的命名空间，`spring.*`/`logging.*` 不归我们管）：
#   1) 该键的字面量出现在 `*/src/main/java/**/*.java` 里（覆盖 @Value("${asura.x.y:默认}")，
#      含全限定写法 @org.springframework...Value(...)）→ 视为被消费
#   2) 或命中某个 `@ConfigurationProperties(prefix = "...")`（键等于前缀，或以 `前缀.` 开头）
#       → 视为被消费（字段名是驼峰，拼不到完整键路径上，只能按前缀认）
#   两条都不满足 → 报"无消费者"。
#
# 自检（必须有，否则脚本会静默通过）：
#   - 扫到的 `asura.*` 键少于 MIN_KEYS 个 → 报错（yml 路径/结构变了）
#   - 扫到的 main java 文件为 0 → 报错
#
# 用法：
#   ./scripts/check-config-keys.sh            # 报告模式
#   ./scripts/check-config-keys.sh --strict   # 有未消费键即退出码 1
#
# 退出码：0 全部有消费者；1 有未消费键或自检失败（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import glob
import re
import sys

strict = '--strict' in sys.argv[1:]
MIN_KEYS = 10          # 现在 76 个；掉到 10 以下说明扫描坏了，不是"仓库变干净了"
NAMESPACE = 'asura'

sources = {f: open(f, encoding='utf-8', errors='ignore').read()
           for f in glob.glob('*/src/main/java/**/*.java', recursive=True)}
blob = '\n'.join(sources.values())
prefixes = set()
for text in sources.values():
    for m in re.finditer(r'ConfigurationProperties\(\s*(?:prefix\s*=\s*)?"([^"]+)"', text):
        prefixes.add(m.group(1))

keys = {}
for f in sorted(glob.glob('*/src/main/resources/application*.yml')):
    stack = []
    for lineno, line in enumerate(open(f, encoding='utf-8', errors='ignore'), 1):
        if re.match(r'^\s*#', line) or not line.strip():
            continue
        m = re.match(r'^(\s*)([A-Za-z0-9_.-]+):(.*)$', line)
        if not m:
            continue
        indent, key = len(m.group(1)), m.group(2)
        while stack and stack[-1][0] >= indent:
            stack.pop()
        stack.append((indent, key))
        keys.setdefault('.'.join(k for _, k in stack), []).append((f, lineno))

mine = {k: v for k, v in keys.items() if k.startswith(NAMESPACE + '.') or k == NAMESPACE}
# 只查叶子键：`asura.task` 这种父级只是分组容器（Spring 眼里它本身不是配置项），
# 查它会得到一堆"无消费者"的假问题；真正会被忽略的是 `asura.task.workers` 这类叶子。
leaves = {k for k in mine if not any(o != k and o.startswith(k + '.') for o in mine)}


def consumed(key):
    # 只认三种真实消费形态，不认"键名出现在日志/异常文案里"：
    #   1) ${key} 或 ${key:默认值}（@Value、@Scheduled 的 cron 占位符）
    #   2) "key" 字面引用（environment.getProperty("asura.x")、@ConditionalOnProperty(name=...)）
    #   3) 命中 @ConfigurationProperties 前缀（字段是驼峰，拼不出完整路径）
    # 曾经用 `key in blob`，结果 asura.task.workers 因为出现在异常消息
    # "asura.task.workers 必须大于 0" 里而被判成"有人读"——把消费方删掉都发现不了。
    k = re.escape(key)
    if re.search(r'\$\{' + k + r'[:}]', blob):
        return True
    if re.search(r'"' + k + r'"', blob):
        return True
    return any(key == p or key.startswith(p + '.') for p in prefixes)


unused = {k: v for k, v in mine.items() if k in leaves and not consumed(k)}

print(f'扫描：{len(sources)} 个 main java 文件、{len(prefixes)} 个 @ConfigurationProperties 前缀；'
      f'yml 里 {len(keys)} 个键，其中 `{NAMESPACE}.*` {len(mine)} 个（叶子 {len(leaves)} 个）')

problems = []
if not sources:
    problems.append('没扫到任何 main java 文件（路径或目录结构变了？）')
if len(mine) < MIN_KEYS:
    problems.append(f'`{NAMESPACE}.*` 键只有 {len(mine)} 个（下限 {MIN_KEYS}），扫描大概率失效')
for k, where in sorted(unused.items()):
    f, lineno = where[0]
    problems.append(f'{f}:{lineno} 配置键 `{k}` 在 main 代码里没有消费者'
                    f'（@Value 字面量或 @ConfigurationProperties 前缀都没命中）')

if problems:
    for p in problems:
        print(f'✗ {p}')
    print(f'✗ 问题 {len(problems)} 处')
    sys.exit(1 if strict else 0)
print(f'✓ {len(leaves)} 个 `{NAMESPACE}.*` 叶子配置键都有消费者')
PY
