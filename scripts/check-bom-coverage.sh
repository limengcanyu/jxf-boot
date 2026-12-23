#!/usr/bin/env bash
# BOM 覆盖率检查：asura-bom 只是根 pom 的导出物，根 pom 管不到的坐标，对外 import 了 BOM 也没有版本。
#
# 查四件事：
#   1) 每个 asura-* 模块都在根 pom 的 <dependencyManagement> 里有一条
#   2) 管理条目的 <type> 与模块 packaging 一致（pom 打包必须是 pom，否则使用方解析成 jar 找不到）
#   3) 模块 pom 引用内部坐标时不许硬编码 <version>（切版本靠 ${project.version}，漏改一处就取到旧包）
#   4) 每个 asura-* 模块都在根 pom 的 <modules> 里（漏登记 = 不进构建，也不进 BOM）
#   5) Elasticsearch 客户端坐标不在根 pom 里管（它们的版本必须与 Boot BOM 联动）
#   6) 根 pom 的 <dependencies>（公共依赖）只放框架基座，不放具体工具库
#
# 用法：
#   ./scripts/check-bom-coverage.sh
#
# 退出码：0 覆盖完整；1 有缺口。

set -uo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root" || exit 2

[ -f pom.xml ] || { echo "找不到根 pom.xml"; exit 2; }

python3 - <<'PY'
import glob, os, re, sys

DEFAULT_GROUP = 'io.github.jiangxingfeng'
problems = []

def strip(pom_text):
    return re.sub(r'<!--.*?-->', '', pom_text, flags=re.S)

root = strip(open('pom.xml').read())

# 模块自身坐标：parent 之后的头部（到 name/description/properties/dependencies/build/modules 为止）
def coords(pom_text):
    s = strip(pom_text)
    s = re.sub(r'<parent>.*?</parent>', '', s, flags=re.S)
    m = re.search(r'<(name|description|properties|dependencies|build|modules|url)\b', s)
    head = s[:m.start()] if m else s
    aid = re.search(r'<artifactId>(.*?)</artifactId>', head)
    if not aid:
        return None
    gid = re.search(r'<groupId>(.*?)</groupId>', head)
    pkg = re.search(r'<packaging>(.*?)</packaging>', head)
    return (gid.group(1).strip() if gid else DEFAULT_GROUP,
            aid.group(1).strip(),
            pkg.group(1).strip() if pkg else 'jar')

modules = {}
for path in sorted(glob.glob('asura-*/pom.xml')):
    c = coords(open(path).read())
    if c is None:
        problems.append(f'{path}: 解析不到 artifactId')
        continue
    modules[c[1]] = (c[0], c[1], c[2], path)

# 根 pom 的 dependencyManagement 条目：(gid, aid) -> type
dm_start = root.find('<dependencyManagement>')
dm_end = root.find('</dependencyManagement>')
if dm_start < 0 or dm_end < 0:
    print('根 pom 没有 <dependencyManagement>')
    sys.exit(1)
dm = root[dm_start:dm_end]
managed = {}
for block in re.findall(r'<dependency>.*?</dependency>', dm, flags=re.S):
    g = re.search(r'<groupId>(.*?)</groupId>', block)
    a = re.search(r'<artifactId>(.*?)</artifactId>', block)
    t = re.search(r'<type>(.*?)</type>', block)
    imp = '<scope>import</scope>' in block
    if not g or not a or imp:
        continue
    managed[(g.group(1).strip(), a.group(1).strip())] = (t.group(1).strip() if t else 'jar')

# 1) + 2) 每个模块都有管理条目，且 type 对得上
for gid, aid, pkg, path in modules.values():
    got = managed.get((gid, aid))
    if got is None:
        problems.append(f'{path}: {gid}:{aid} 不在根 pom 的 dependencyManagement 里（对外 BOM 里就没有版本）')
    elif got != pkg:
        problems.append(f'{path}: {gid}:{aid} 管理条目 type={got}，但 packaging={pkg}')

# 6) 根 pom 的 <dependencies> 只许放框架基座
#    父 pom 的 <dependencies> 会被**每个**模块继承，等于把库硬塞给全部消费者：
#    曾经这里有 fastjson2 / feilong / xxl-tool（全仓零使用）、guava / hutool-all / commons-lang3 /
#    jackson-databind（只有一两个模块用）。消费者引入任何一个小模块，classpath 里就多出两套 JSON 库、
#    四个工具库。工具库一律由用它的模块自己声明；根 pom 只留 Boot 的 starter 和 lombok。
# 注意：<dependencyManagement> 内部也有一个 <dependencies>，必须先切掉，否则会把 173 条管理项当成公共依赖
root_no_mgmt = re.sub(r'<dependencyManagement>.*?</dependencyManagement>', '', root, flags=re.S)
root_pub_start = root_no_mgmt.find('<dependencies>')
root_pub_end = root_no_mgmt.find('</dependencies>')
root_public_deps = []
if root_pub_start >= 0 and root_pub_end > root_pub_start:
    for block in re.findall(r'<dependency>.*?</dependency>', root_no_mgmt[root_pub_start:root_pub_end], flags=re.S):
        g = re.search(r'<groupId>(.*?)</groupId>', block)
        a = re.search(r'<artifactId>(.*?)</artifactId>', block)
        if g and a:
            root_public_deps.append((g.group(1).strip(), a.group(1).strip()))

BASE_ALLOWED = ('org.springframework.boot', 'org.projectlombok')
for (group, artifact) in root_public_deps:
    if group not in BASE_ALLOWED:
        problems.append(
            f'根 pom 的 <dependencies> 放了 {group}:{artifact}：父 pom 的依赖会被全部模块继承，'
            f'请挪到真正使用它的模块')

# 5) Elasticsearch 客户端族不许在根 pom 里覆盖版本
#    elasticsearch-java（高层 API）与 elasticsearch-rest5-client（传输层）必须同版本，
#    而后者由 spring-boot-elasticsearch 传递引入、版本只由 Boot BOM 决定。
#    只覆盖前者会得到 9.5.7 / 9.5.6 混搭：编译过、启动过，第一次真正发请求才 NoSuchMethodError。
ES_FAMILIES = ('co.elastic.clients', 'org.elasticsearch.client')
for (gid, aid) in managed:
    if gid in ES_FAMILIES:
        problems.append(
            f'根 pom 管理了 {gid}:{aid}：ES 客户端版本必须与 Boot BOM 一起走，'
            f'覆盖一半就是版本混搭（见 pom.xml 里那段注释）')

# 3) 模块 pom 里引用内部坐标不许带 <version>
for gid, aid, pkg, path in modules.values():
    text = strip(open(path).read())
    for block in re.findall(r'<dependency>.*?</dependency>', text, flags=re.S):
        g = re.search(r'<groupId>(.*?)</groupId>', block)
        a = re.search(r'<artifactId>(.*?)</artifactId>', block)
        if not g or not a:
            continue
        key = (g.group(1).strip(), a.group(1).strip())
        if key in managed and re.search(r'<version>(.*?)</version>', block):
            problems.append(f'{path}: {key[0]}:{key[1]} 写死了 <version>，应交给 dependencyManagement')

# 4) 模块都在根 <modules> 里
listed = set(re.findall(r'<module>(.*?)</module>', root))
for gid, aid, pkg, path in modules.values():
    folder = path.rsplit('/pom.xml', 1)[0]
    if folder not in listed:
        problems.append(f'{path}: 模块 {folder} 不在根 pom 的 <modules> 里')

if problems:
    print('BOM 覆盖检查失败：')
    for p in problems:
        print('  - ' + p)
    sys.exit(1)

print(f'BOM 覆盖检查通过：{len(modules)} 个模块全部被管理，无硬编码内部版本。')
PY