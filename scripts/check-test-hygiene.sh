#!/usr/bin/env bash
# 测试资源卫生检查：拦住三类"测试本身在漏资源/用了已删除 API"的写法。
#
# 为什么单列一项：
#   这三类问题的共同点是——**测试照样绿**，代价在别处。
#   asura-consul 4.6.190 就是实例：IT 每个请求 `HttpClient.newHttpClient()`，
#   每个方法新建一个连接池且从不 close，请求一多 Consul 直接 429，
#   报错长成 "Unrecognized token 'Your'"（把限流正文当 JSON 解析），
#   看上去像序列化 bug，实际是测试自己把中间件打挂。
#
# 判定：
#   1) @MockBean / @SpyBean：Spring Boot 3.4 起移除，Boot 4 上根本不存在。
#      能用是因为有人手工加了 spring-boot-test 的旧包，迟早炸。
#   2) 方法体内 HttpClient.newHttpClient() / newBuilder()：
#      字段上创建（private final / static final）是正常的，一个实例一个池；
#      方法里创建就是每次调用一个新池，且没有 close 的地方。
#   3) 方法体内 RestClient.create() / RestClient.builder()：同上。
#
# baseline（scripts/test-hygiene-baseline.txt）：登记存量命中，一行一条 `模块  文件名`。
# 棘轮：修好一个删一行，只减不增。存量不清零，CI 就没法把这一项当门禁。
#
# 用法：
#   ./scripts/check-test-hygiene.sh               # 全仓报告
#   ./scripts/check-test-hygiene.sh --strict      # 有命中即退出码 1
#   ./scripts/check-test-hygiene.sh asura-kafka   # 只看某几个模块
#
# 退出码：0 合规（或报告模式）；1 有命中（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import os
import re
import sys

REMOVED_API = re.compile(r'@(?:MockBean|SpyBean)\b')
HTTP_CLIENT = re.compile(r'HttpClient\.(?:newHttpClient|newBuilder)\s*\(')
REST_CLIENT = re.compile(r'RestClient\.(?:create|builder)\s*\(')
FIELD_DECL = re.compile(r'^\s*(?:@\w+\s+)*(?:private|protected|public|static|final)\b')

args = sys.argv[1:]
strict = '--strict' in args
targets = [a for a in args if not a.startswith('-')]

modules = targets or sorted(
    d for d in os.listdir('.')
    if d.startswith('asura-') and os.path.isdir(d)
)

baseline = set()
baseline_path = 'scripts/test-hygiene-baseline.txt'
if os.path.isfile(baseline_path):
    for line in open(baseline_path, encoding='utf-8'):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        parts = line.split()
        if len(parts) >= 2:
            baseline.add((parts[0], parts[1]))

hits = []

for mod in modules:
    if not os.path.isdir(mod):
        print(f'[跳过] {mod} 不存在')
        continue
    for root_dir, _, files in os.walk(os.path.join(mod, 'src')):
        for name in files:
            if not name.endswith('.java'):
                continue
            path = os.path.join(root_dir, name)
            rel = os.path.relpath(path, mod)
            for ln, line in enumerate(open(path, encoding='utf-8', errors='ignore'), 1):
                stripped = line.strip()
                if stripped.startswith(('//', '*', '/*')):
                    continue
                if REMOVED_API.search(line):
                    hits.append((mod, f'{rel}:{ln}', 'Boot 4 已移除的 @MockBean/@SpyBean'))
                    continue
                for pattern, label in ((HTTP_CLIENT, '方法内新建 HttpClient'),
                                       (REST_CLIENT, '方法内新建 RestClient')):
                    if not pattern.search(line):
                        continue
                    if FIELD_DECL.match(line):
                        break          # 字段声明，允许
                    hits.append((mod, f'{rel}:{ln}', label))
                    break

print(f'扫描 {len(modules)} 个模块的 src')

if not hits:
    print('测试资源卫生检查通过：无已移除 API、无方法内新建 HTTP 客户端。')
    sys.exit(0)

def in_baseline(mod, loc):
    fname = os.path.basename(loc.split(':')[0])
    return (mod, fname) in baseline

new_hits = [h for h in hits if not in_baseline(h[0], h[1])]
old_hits = [h for h in hits if in_baseline(h[0], h[1])]

if old_hits:
    print(f'\n已在 baseline 登记 {len(old_hits)} 处（存量，不计为失败）')

if not new_hits:
    print('除 baseline 外没有新增命中，测试资源卫生检查通过。')
    sys.exit(0)

hits = new_hits
by_mod = {}
for mod, loc, what in hits:
    by_mod.setdefault(mod, []).append((loc, what))

print(f'\n发现 {len(hits)} 处未登记命中，分布在 {len(by_mod)} 个模块：')
for mod in sorted(by_mod):
    print(f'  {mod}  ({len(by_mod[mod])} 处)')
    for loc, what in by_mod[mod]:
        print(f'    {loc:<62} {what}')

print('\n修法：')
print('  - @MockBean -> @MockitoBean，@SpyBean -> @MockitoSpyBean（org.springframework.test.context.bean.override.mockito）')
print('  - HttpClient 提到 static final 字段复用；需要不同超时的另起一个命名常量，不要每次请求新建')
print('  - RestClient 同样提到字段，或用注入的 RestClient.Builder')

if strict:
    sys.exit(1)
sys.exit(0)
PY