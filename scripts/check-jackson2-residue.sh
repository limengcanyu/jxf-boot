#!/usr/bin/env bash
# Jackson 代际残留检查：仓库已经全面切到 Jackson 3（tools.jackson），
# 这里拦住"又悄悄用回 Jackson 2（com.fasterxml.jackson.databind / core）"的改动。
#
# 为什么不能只靠"测试通过"来判断：
#   Jackson 2 和 Jackson 3 的 ObjectMapper 序列化普通 POJO 的输出几乎一样，
#   JsonNode 的读法也一样。把 tools.jackson 换回 com.fasterxml.jackson，
#   绝大多数断言照样绿——asura-kafka 4.6.189 换 JSON 序列化器时就是全绿，
#   必须单独断言"跑的是哪个实现"。所以这条只能静态查。
#
# 判定：
#   1) main 代码 import com.fasterxml.jackson.databind.* 或 com.fasterxml.jackson.core.* -> 违规
#      （注释里提到这两个包名不算，只认 import 行）
#   2) 模块 pom 声明 com.fasterxml.jackson.core:jackson-databind 或 jackson-core -> 违规
#      即使 scope=test 也算：test 里用 Jackson 2 造断言，同样是在给"两代并存"续命
#      **必须同时匹配 groupId**：Jackson 3 的坐标是 tools.jackson.core:jackson-databind，
#      artifactId 一模一样，只看 artifactId 会把 Jackson 3 误报成残留。
#
# 明确允许的两类：
#   - com.fasterxml.jackson.core:jackson-annotations：Jackson 3 复用同一套注解 jar，必须留着
#   - asura-jackson 模块：它就是 Jackson 用法的演示/对照模块，故意保留 Jackson 2 写法
#
# baseline（scripts/jackson2-baseline.txt）：登记"有正当理由保留 Jackson 2"的模块，
# 一行一个，格式 `模块名  理由`。棘轮：理由消失就删行，只减不增。
#
# 用法：
#   ./scripts/check-jackson2-residue.sh                # 全仓报告，退出码恒为 0
#   ./scripts/check-jackson2-residue.sh --strict       # 有命中即退出码 1
#   ./scripts/check-jackson2-residue.sh asura-kafka    # 只看某几个模块
#
# 退出码：0 合规（或报告模式）；1 有残留（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import os
import re
import sys

ALLOWED_MODULES = {'asura-jackson'}
BAD_IMPORT = re.compile(r'^\s*import\s+(?:static\s+)?com\.fasterxml\.jackson\.(?:databind|core)\.')
DEP_BLOCK = re.compile(r'<dependency>(.*?)</dependency>', re.S)


def is_jackson2_dep(block):
    """同时看 groupId 和 artifactId：tools.jackson.core:jackson-databind 是 Jackson 3。"""
    if not re.search(r'<artifactId>\s*jackson-(?:databind|core)\s*</artifactId>', block):
        return False
    return bool(re.search(r'<groupId>\s*com\.fasterxml\.jackson\.core\s*</groupId>', block))

args = sys.argv[1:]
strict = '--strict' in args
targets = [a for a in args if not a.startswith('-')]

# baseline：模块 -> 理由
baseline = {}
baseline_path = 'scripts/jackson2-baseline.txt'
if os.path.isfile(baseline_path):
    for line in open(baseline_path, encoding='utf-8'):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        parts = line.split(None, 1)
        baseline[parts[0]] = parts[1] if len(parts) > 1 else '（未写理由）'

modules = targets or sorted(
    d for d in os.listdir('.')
    if d.startswith('asura-') and os.path.isdir(d)
)

hits = []

for mod in modules:
    if mod in ALLOWED_MODULES:
        continue
    if not os.path.isdir(mod):
        print(f'[跳过] {mod} 不存在')
        continue

    pom = os.path.join(mod, 'pom.xml')
    if os.path.isfile(pom):
        text = open(pom, encoding='utf-8', errors='ignore').read()
        for blk in DEP_BLOCK.findall(text):
            if is_jackson2_dep(blk):
                hits.append((mod, 'pom.xml', '声明 com.fasterxml.jackson.core:jackson-databind / jackson-core'))

    for root_dir, _, files in os.walk(os.path.join(mod, 'src')):
        for name in files:
            if not name.endswith('.java'):
                continue
            path = os.path.join(root_dir, name)
            rel = os.path.relpath(path, mod)
            for ln, line in enumerate(open(path, encoding='utf-8', errors='ignore'), 1):
                if BAD_IMPORT.match(line):
                    hits.append((mod, f'{rel}:{ln}', 'import Jackson 2'))

print(f'扫描 {len(modules)} 个模块')
print(f'  豁免（演示模块）：{", ".join(sorted(ALLOWED_MODULES)) or "无"}')
if baseline:
    print(f'  已登记保留：{", ".join(sorted(baseline))}')

if not hits:
    print('\nJackson 代际检查通过：没有 Jackson 2 的 import 或依赖声明。')
    sys.exit(0)

new_hits = [(m, l, w) for m, l, w in hits if m not in baseline]
old_hits = [(m, l, w) for m, l, w in hits if m in baseline]

if old_hits:
    print(f'\n已在 baseline 登记（有正当理由，不计为违规）：')
    by_mod = {}
    for mod, loc, what in old_hits:
        by_mod.setdefault(mod, []).append((loc, what))
    for mod in sorted(by_mod):
        print(f'  {mod}  —— {baseline[mod]}')
        for loc, what in by_mod[mod]:
            print(f'    {loc:<52} {what}')

if not new_hits:
    print('\n除已登记项外，没有新增的 Jackson 2 残留。')
    sys.exit(0)

by_mod = {}
for mod, loc, what in new_hits:
    by_mod.setdefault(mod, []).append((loc, what))

print(f'\n发现 {len(new_hits)} 处未登记的 Jackson 2 残留，分布在 {len(by_mod)} 个模块：')
for mod in sorted(by_mod):
    print(f'  {mod}  ({len(by_mod[mod])} 处)')
    for loc, what in by_mod[mod][:8]:
        print(f'    {loc:<58} {what}')
    if len(by_mod[mod]) > 8:
        print(f'    …… 另有 {len(by_mod[mod]) - 8} 处')

print('\n修法：')
print('  - import 换成 tools.jackson.databind.* / tools.jackson.core.*')
print('  - pom 删掉 com.fasterxml.jackson.core:jackson-databind（Jackson 3 的坐标是 tools.jackson.core，由 Boot BOM 提供）')
print('  - 若确实要测"Jackson 2 异常类也能被兜住"，在 scripts/jackson2-baseline.txt 登记模块名 + 理由')

if strict:
    sys.exit(1)
sys.exit(0)
PY