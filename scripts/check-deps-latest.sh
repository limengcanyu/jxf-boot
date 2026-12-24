#!/usr/bin/env bash
# 依赖版本巡检：受管第三方坐标 vs Maven Central 上的最新版。
#
# 为什么要有这个脚本：
#   4.6.225 / 4.6.229 两次"依赖全量升级"都是手工写 Python 临时跑的——每次重写一遍，
#   跑完脚本就丢了。而"有没有过时依赖"恰恰是每轮都该问一次的问题。
#
# 范围：
#   只查所有 pom 的 <dependencyManagement> 里**显式写了版本**的第三方坐标
#   （org.asura.* / io.github.jiangxingfeng.* 是本仓库自身，跳过）。
#   Boot BOM 传递管理的（hibernate / tomcat / spring-kafka 等）不在这里管，
#   它们跟着 spring-boot-dependencies 走，升 Boot 就是升它们。
#
# 判定"最新"的三条规则，每条都是假阳性踩出来的：
#   1) 候选与当前版本**形态要一致**：当前是纯数字点分（可带 -RC1/-M1 这类限定符），
#      候选也必须是纯数字点分。Central 上有人用怪异 tag 发版，例如
#      neo4j-ogm-bolt-driver 的 `v3.2.13`、jedis 的 `jedis-3.6.2`、
#      spring-cloud-dependencies 的 `Hoxton.SR9`——按字符串排序会把它们当"最新"，
#      按语义排序又会因为首段不是数字而抛异常。直接排除，比猜映射表稳。
#   2) 预发布不参与比较：-M1 / -RC1 / -alpha / -beta / -SNAPSHOT / -preview / -incubating。
#   3) 段数不同按末尾补 0 比较（4.2 与 4.2.1 是 patch 关系，不是两个无关版本）。
#
# 另外顺带查一件事：同一坐标在多个 pom 里写了**不同版本**（版本分裂）。
# 这类问题比"过时"严重得多——它意味着某个模块实际用的版本取决于 pom 顺序。
#
# 用法：
#   ./scripts/check-deps-latest.sh              # 巡检，仅提示（始终 exit 0）
#   ./scripts/check-deps-latest.sh --strict     # 有过时就 exit 1（给体检用）
#   ./scripts/check-deps-latest.sh --explain org.springdoc:springdoc-openapi-bom
#                                               # 打印该坐标的全部候选与筛选理由
#   ./scripts/check-deps-latest.sh --no-cache   # 忽略本地缓存，重查 Central
#
# 网络：需要访问 repo1.maven.org。查询失败（404 / 超时 / 私库坐标）记为"无法查询"，
#       不算过时——离线环境下这个脚本会退化成"什么都没查到"，不会误报。
#
# 缓存：/tmp/asura-deps-meta-cache.json，默认 6 小时内复用，避免连续跑体检时反复打 Central。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import concurrent.futures
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

ARGS = sys.argv[1:]
STRICT = '--strict' in ARGS
NO_CACHE = '--no-cache' in ARGS
EXPLAIN = None
if '--explain' in ARGS:
    i = ARGS.index('--explain')
    if i + 1 >= len(ARGS):
        print('--explain 需要一个坐标，例如 --explain org.springdoc:springdoc-openapi-bom', file=sys.stderr)
        sys.exit(2)
    EXPLAIN = ARGS[i + 1]

SELF_PREFIXES = ('org.asura', 'io.github.jiangxingfeng')
CACHE_PATH = '/tmp/asura-deps-meta-cache.json'
CACHE_TTL = 6 * 3600
PRE_RELEASE = re.compile(r'(?i)(snapshot|alpha|beta|-rc\d*|\.m\d|-m\d|preview|incubating|cr\d)')
# "可比较"的版本：必须以数字开头。`4.1.115.Final`、`1.0.7.RELEASE` 这种量词后缀是
# Central 上的常态，必须接受；而 `v3.2.13`、`jedis-3.6.2`、`Hoxton.SR9` 以字母开头，
# 那是别人乱打 tag，一律排除。
COMPARABLE = re.compile(r'^\d')
LEADING_NUM = re.compile(r'^v?\d')


# ---------- pom 解析 ----------
def local(tag):
    return tag.split('}')[-1]


def children(node, name):
    return [c for c in node if local(c.tag) == name]


def text_of(node, name):
    for c in node:
        if local(c.tag) == name:
            return (c.text or '').strip()
    return None


def collect_properties(root):
    """全仓 properties 合并成一张表：${xxx.version} 这类引用靠它展开。

    同键多值时取"后出现的"——根 pom 在前、模块在后，模块想覆盖就覆盖，
    与 Maven 的继承语义方向一致（子 pom 覆盖父 pom）。冲突本身不在这里报，
    它属于 pom 卫生问题，不是版本巡检要管的事。
    """
    table = {}
    for pom in root.iter():
        pass
    return table


def load_pom(path):
    try:
        return ET.fromstring(open(path, 'rb').read())
    except Exception:
        return None


def walk_poms():
    out = []
    for dirpath, dirnames, filenames in os.walk('.'):
        dirnames[:] = [d for d in dirnames
                       if d not in ('.git', 'target', 'node_modules', '.idea')]
        if 'pom.xml' in filenames:
            out.append(os.path.join(dirpath, 'pom.xml'))
    return sorted(out)


def gather():
    poms = walk_poms()
    props = {}
    parsed = []
    for p in poms:
        r = load_pom(p)
        if r is None:
            continue
        parsed.append((p, r))
        for node in r.iter():
            if local(node.tag) != 'properties':
                continue
            for c in node:
                props[local(c.tag)] = (c.text or '').strip()

    def expand(v):
        for _ in range(6):
            m = re.findall(r'\$\{([^}]+)\}', v)
            if not m:
                break
            for k in m:
                if k in props:
                    v = v.replace('${' + k + '}', props[k])
        return v

    coords = {}      # (g,a) -> {'versions': {v: [poms]}}
    unresolved = []  # 含未解析属性，跳过
    for path, r in parsed:
        for dm in r.iter():
            if local(dm.tag) != 'dependencyManagement':
                continue
            # 注意层级：dependencyManagement > dependencies > dependency。
            # 直接遍历 dm 的子节点只会看到 <dependencies>，一个坐标都取不到（第一版就是）。
            for dep in dm.iter():
                if local(dep.tag) != 'dependency':
                    continue
                g = text_of(dep, 'groupId') or ''
                a = text_of(dep, 'artifactId') or ''
                v = text_of(dep, 'version')
                if not v or not g or not a:
                    continue
                if g.startswith(SELF_PREFIXES):
                    continue
                if '${' in v:
                    v2 = expand(v)
                    if '${' in v2:
                        unresolved.append(f'{g}:{a} ({v})')
                        continue
                    v = v2
                coords.setdefault((g, a), {}).setdefault(v.strip(), []).append(path)
    return coords, unresolved


# ---------- 版本比较 ----------
def split_ver(v):
    """'4.2.1' -> ['4','2','1']；'2.2.0-M2' 已在上游被预发布规则排除。"""
    return v.split('.')


def cmp_key(v):
    parts = split_ver(v)
    nums = []
    for p in parts:
        if p.isdigit():
            nums.append(int(p))
        else:
            break           # `4.1.115.Final` 的 Final、`1.0.7.RELEASE` 的 RELEASE 只是量词
    while nums and nums[-1] == 0:
        nums.pop()          # 末尾补 0 等价，去掉后再按字典序比
    return nums or [0]


def newer(a, b):
    ka, kb = cmp_key(a), cmp_key(b)
    n = max(len(ka), len(kb))
    ka += [0] * (n - len(ka))
    kb += [0] * (n - len(kb))
    return ka > kb


def level(cur, latest):
    c, l = cmp_key(cur), cmp_key(latest)
    n = max(len(c), len(l))
    c += [0] * (n - len(c))
    l += [0] * (n - len(l))
    if l[0] != c[0]:
        return 'major'
    if len(l) > 1 and len(c) > 1 and l[1] != c[1]:
        return 'minor'
    return 'patch'


# ---------- Central 查询 ----------
def load_cache():
    try:
        data = json.load(open(CACHE_PATH))
        if time.time() - data.get('_ts', 0) < CACHE_TTL:
            return data.get('entries', {})
    except Exception:
        pass
    return {}


def save_cache(entries):
    try:
        json.dump({'_ts': time.time(), 'entries': entries}, open(CACHE_PATH, 'w'))
    except Exception:
        pass


CACHE = {} if NO_CACHE else load_cache()


def fetch(g, a):
    key = f'{g}:{a}'
    if key in CACHE:
        return CACHE[key]
    url = f"https://repo1.maven.org/maven2/{g.replace('.', '/')}/{a}/maven-metadata.xml"
    try:
        req = urllib.request.Request(url, headers={'User-Agent': 'asura-dep-check'})
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = resp.read()
    except urllib.error.HTTPError as e:
        return {'error': f'HTTP {e.code}'}
    except Exception as e:
        return {'error': type(e).__name__}
    try:
        r = ET.fromstring(data)
        versions = [(v.text or '').strip() for v in r.iter() if local(v.tag) == 'version']
        release = ''
        for n in r.iter():
            if local(n.tag) == 'release':
                release = (n.text or '').strip()
        return {'versions': [v for v in versions if v], 'release': release}
    except Exception:
        return {'error': 'parse'}


def pick_latest(cur, meta):
    """返回 (latest, 排除说明)。"""
    if 'error' in meta:
        return None, meta['error']
    cands = []
    dropped = []
    for v in meta.get('versions', []):
        if PRE_RELEASE.search(v):
            dropped.append(f'{v}(预发布)')
            continue
        if not COMPARABLE.match(v):
            dropped.append(f'{v}(怪 tag)')
            continue
        cands.append(v)
    if not cands:
        # 全线都是预发布线（例如 commons-fileupload2 只有 2.0.0-M1..M5）时，
        # 用 release 字段兜底：release 就是当前版本，说明已经站在最新处，不算"查不到"。
        rel = meta.get('release') or ''
        if rel and rel == cur:
            return cur, '当前即最新（该构件全线预发布）'
        return None, '没有可比候选'
    latest = cands[0]
    for v in cands[1:]:
        if newer(v, latest):
            latest = v
    return latest, ('排除 ' + '、'.join(dropped[:3]) if dropped else '')


# ---------- 主流程 ----------
coords, unresolved = gather()

if EXPLAIN:
    g, _, a = EXPLAIN.partition(':')
    meta = fetch(g, a)
    if 'error' in meta:
        print(f'{EXPLAIN}: 查询失败（{meta["error"]}）')
        sys.exit(1)
    cur = coords.get((g, a))
    cur_v = list(cur)[0] if cur else '(未受管)'
    latest, note = pick_latest(cur_v if cur else '0', meta)
    print(f'{EXPLAIN}')
    print(f'  当前受管版本：{cur_v}')
    print(f'  选中最新版：{latest}')
    print(f'  release 字段：{meta.get("release")}')
    print(f'  候选（共 {len(meta.get("versions", []))} 个，尾部 8 个）：'
          f'{", ".join(meta.get("versions", [])[-8:])}')
    if note:
        print(f'  {note}')
    sys.exit(0)

if not coords:
    print('未找到任何受管第三方坐标（pom 解析异常？）')
    sys.exit(2)

keys = sorted(coords)
with concurrent.futures.ThreadPoolExecutor(max_workers=16) as ex:
    metas = dict(zip(keys, ex.map(lambda k: fetch(*k), keys)))

save_cache(CACHE | {f'{g}:{a}': m for (g, a), m in metas.items() if 'versions' in m})

outdated, unknown, split = [], [], []
for (g, a) in keys:
    vers = coords[(g, a)]
    if len(vers) > 1:
        split.append((f'{g}:{a}', vers))
    cur = sorted(vers)[0]
    latest, note = pick_latest(cur, metas[(g, a)])
    if latest is None:
        unknown.append((f'{g}:{a}', note))
        continue
    if newer(latest, cur):
        outdated.append((f'{g}:{a}', cur, latest, level(cur, latest)))

print(f'依赖版本巡检：{len(keys)} 个受管第三方坐标'
      f'（自身模块已排除，{len(unresolved)} 个属性未解析已跳过）')
if unresolved:
    print('  未解析：' + '、'.join(unresolved[:5]))

if split:
    print()
    print(f'版本分裂 {len(split)} 处（同一坐标在不同 pom 里版本不同，优先修）：')
    for name, vers in split:
        print(f'  {name:<62} ' + ' / '.join(f'{v}（{len(ps)} 处）' for v, ps in vers.items()))

if outdated:
    print()
    print(f'过时 {len(outdated)} 处：')
    print(f'  {"坐标":<62} {"当前":<12} {"最新":<12} 级别')
    for name, cur, latest, lv in sorted(outdated, key=lambda x: x[0]):
        print(f'  {name:<62} {cur:<12} {latest:<12} {lv}')
else:
    print()
    print('过时 0 处：所有受管第三方坐标都是 Central 上的最新版。')

if unknown:
    print()
    print(f'无法查询 {len(unknown)} 个（私库坐标 / 404 / 超时，不算过时）：')
    for name, why in unknown[:8]:
        print(f'  {name:<62} {why}')

problems = len(outdated) + len(split)
print()
print(f'结论：{"发现问题 " + str(problems) + " 处" if problems else "无问题"}'
      f'（无法查询 {len(unknown)} 个）')
if STRICT and problems:
    sys.exit(1)
sys.exit(0)
PY