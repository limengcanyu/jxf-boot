#!/usr/bin/env bash
# 端口与文档一致性检查。
#
# 三个方向都查：
#   1) 代码里有 server.port，但 ARCHITECTURE.md 的模块表没标端口  -> 缺标注
#   2) ARCHITECTURE.md 标了端口，但代码里没有这个端口号           -> 标注过期
#   3) ARCHITECTURE.md 标了端口，代码里压根没有 server.port       -> 缺配置（会静默起在 8080）
#
# 只认 web 端口：yml 的 `port: 8080` / `port: ${SERVER_PORT:8173}` 与 properties 的 `server.port=8080`。
# 中间件端口（6379 / 5672 / 5701）也在文件里，但它们写在别的配置段下，本脚本按行取，
# 会把它们一起扫进来——所以文档里允许写多个端口，只要代码里也有其中之一即视为一致。
#
# 用法：
#   ./scripts/check-doc-ports.sh          # 全仓
#   ./scripts/check-doc-ports.sh asura-kafka
#
# 退出码：0 一致；1 有不一致。

set -uo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root" || exit 2

doc="ARCHITECTURE.md"
[ -f "$doc" ] || { echo "找不到 $doc"; exit 2; }

python3 - "$@" <<'PY'
import os, re, sys, glob

doc_path = 'ARCHITECTURE.md'
targets = sys.argv[1:]

def code_ports(module):
    ps = set()
    for f in glob.glob(os.path.join(module, 'src', 'main', 'resources', 'application*')):
        for ln in open(f, encoding='utf-8', errors='ignore').read().splitlines():
            st = ln.strip()
            if st.startswith('#') or 'port' not in st:
                continue
            # properties 里的占位符写法（server.port=${SERVER_PORT:8160}）也要认，
            # 只认 =\d+ 会把 asura-deploy / asura-neo4j 误判成"没配端口"
            m = (re.search(r'server\.port\s*=\s*\$\{\w+:(\d+)\}', st)
                 or re.search(r'port:\s*\$\{\w+:(\d+)\}', st)
                 or re.search(r'port:\s*(\d+)\s*$', st)
                 or re.search(r'server\.port\s*=\s*(\d+)', st))
            if m:
                ps.add(int(m.group(1)))
    return ps

# 收集文档里每个模块行标注的端口
doc_ports = {}
for ln in open(doc_path, encoding='utf-8'):
    m = re.match(r'^\|\s*`(asura-[a-z0-9\-]+)`\s*\|', ln)
    if not m:
        continue
    mod = m.group(1)
    nums = set()
    if '端口' in ln:
        seg = ln.split('端口', 1)[1]
        # 先抹掉 IP 地址，否则 "只绑 127.0.0.1" 里的 127 会被当成端口
        seg = re.sub(r'\d+\.\d+\.\d+\.\d+', ' ', seg)
        nums = {int(x) for x in re.findall(r'(?<![\w.])(\d{3,5})(?![\w.])', seg)}
    doc_ports.setdefault(mod, set()).update(nums)

modules = targets or sorted(
    d for d in os.listdir('.') if d.startswith('asura-') and os.path.isdir(d)
)

bad = 0
for mod in modules:
    if not os.path.isdir(mod):
        print(f"[跳过] {mod} 不存在")
        continue
    cp = code_ports(mod)
    dp = doc_ports.get(mod)
    if not cp:
        # 文档给了端口、代码却没有 server.port：不是"纯库"，是配置漏了。
        # 这类模块会安静地起在 8080——asura-mongodb 就这么藏的，README 与模块表都写 8093，
        # 真机 curl 8093 直接连不上；而下面的 `not dp` 分支永远走不到它。
        if dp:
            print(f"[缺配置] {mod}：文档写端口 {sorted(dp)}，代码里没有 server.port（默认起在 8080）")
            bad += 1
        continue                      # 两边都没有：纯库 / 不伺候 HTTP 的模块
    if not dp:
        print(f"[缺标注] {mod}：代码端口 {sorted(cp)}，ARCHITECTURE 表里没有端口")
        bad += 1
    elif not (cp & dp):
        print(f"[不一致] {mod}：代码端口 {sorted(cp)}，文档写 {sorted(dp)}")
        bad += 1

if bad == 0:
    print(f"端口标注一致：{len(modules)} 个模块已核对。")
    sys.exit(0)
print(f"\n共 {bad} 处不一致。")
sys.exit(1)
PY