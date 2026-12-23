#!/usr/bin/env bash
# H2 残留检查：本仓库一律用真实数据库（MySQL / PostgreSQL），不用 H2 冒充。
#
# 规则来源（用户硬约束）：
#   - main 配置连本地真实库（本机 Docker 起 MySQL 18 / PostgreSQL 18）
#   - IT 用 Testcontainers 起真实库，不用 jdbc:h2:mem
#
# 为什么必须静态拦：
#   H2 的 MySQL 兼容模式能跑通 80% 的 SQL，剩下的 20%（窗口函数、JSON 函数、
#   唯一索引大小写、`ON DUPLICATE KEY` 语义）恰好是生产才会踩的地方。
#   H2 上全绿的测试，换成真实库可能直接起不来——这类"假绿"只有清单能拦住。
#
# 判定（三处都查）：
#   1) 模块 pom 声明 com.h2database:h2
#   2) src/main/resources 或 src/test/resources 里出现 jdbc:h2
#   3) Java 里 import org.h2.* / 引用 org.h2.Driver
#
# 用法：
#   ./scripts/check-h2-residue.sh              # 全仓报告，退出码恒为 0
#   ./scripts/check-h2-residue.sh --strict     # 有命中即退出码 1
#   ./scripts/check-h2-residue.sh asura-batch  # 只看某几个模块
#
# 退出码：0 合规（或报告模式）；1 有残留（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import os
import re
import sys

BAD_ARTIFACT = re.compile(r'<groupId>\s*com\.h2database\s*</groupId>|<artifactId>\s*h2\s*</artifactId>')
BAD_URL = re.compile(r'jdbc:h2', re.I)
BAD_JAVA = re.compile(r'^\s*import\s+org\.h2\.|org\.h2\.Driver')

args = sys.argv[1:]
strict = '--strict' in args
targets = [a for a in args if not a.startswith('-')]

modules = targets or sorted(
    d for d in os.listdir('.')
    if d.startswith('asura-') and os.path.isdir(d)
)

hits = []

for mod in modules:
    if not os.path.isdir(mod):
        print(f'[跳过] {mod} 不存在')
        continue

    pom = os.path.join(mod, 'pom.xml')
    if os.path.isfile(pom):
        text = open(pom, encoding='utf-8', errors='ignore').read()
        # 同一个 dependency 块里同时出现 groupId 和 artifactId 才算；避免把别的 h2 误判
        for blk in re.findall(r'<dependency>.*?</dependency>', text, re.S):
            if '<artifactId>h2</artifactId>' in blk and 'com.h2database' in blk:
                hits.append((mod, 'pom.xml', '声明 com.h2database:h2 依赖'))

    for root_dir, _, files in os.walk(mod):
        if f'{os.sep}target{os.sep}' in root_dir + os.sep:
            continue
        for name in files:
            path = os.path.join(root_dir, name)
            rel = os.path.relpath(path, mod)
            low = name.lower()
            if low.endswith(('.java',)):
                for ln, line in enumerate(open(path, encoding='utf-8', errors='ignore'), 1):
                    if BAD_JAVA.match(line):
                        hits.append((mod, f'{rel}:{ln}', 'Java 代码 import org.h2'))
            elif low.endswith(('.yml', '.yaml', '.properties', '.sql', '.xml')):
                for ln, line in enumerate(open(path, encoding='utf-8', errors='ignore'), 1):
                    if BAD_URL.search(line):
                        hits.append((mod, f'{rel}:{ln}', '配置里出现 jdbc:h2'))

print(f'扫描 {len(modules)} 个模块')

if not hits:
    print('H2 残留检查通过：没有 H2 依赖、jdbc:h2 连接串或 org.h2 引用。')
    sys.exit(0)

by_mod = {}
for mod, loc, what in hits:
    by_mod.setdefault(mod, []).append((loc, what))

print(f'\n发现 {len(hits)} 处 H2 残留，分布在 {len(by_mod)} 个模块：')
for mod in sorted(by_mod):
    print(f'  {mod}')
    for loc, what in by_mod[mod]:
        print(f'    {loc:<52} {what}')

print('\n修法：')
print('  - main：spring.datasource.url 指向本地真实库（jdbc:postgresql://localhost:5432/... 或 jdbc:mysql://localhost:3306/...）')
print('  - IT：用 Testcontainers 起真实库，基类见 asura-test/.../container/')
print('  - pom：删掉 h2 依赖')

if strict:
    sys.exit(1)
sys.exit(0)
PY