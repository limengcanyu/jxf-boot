#!/usr/bin/env bash
# 测试类名是否落在 surefire / failsafe 的拾取范围内（第 18 项结构校验）。
#
# 背景：Maven 跑不跑一个测试类，只看**文件名**匹不匹配插件配置的 includes/excludes，与类里写了什么无关。
# 本仓库根 pom 把 surefire 的 excludes 显式设成 `**/*IT.java`，failsafe（integration profile）的
# includes 显式设成 `**/*IT.java`——注意这是**覆盖**默认值：failsafe 默认还认 `IT*.java` 和
# `*ITCase.java`，覆盖之后就不认了。
#
# 于是写了 `OrderSpec.java`（带 @Test）或者 `ITFoo.java` 这种名字，测试**永远不会被执行**：
# 编译通过、`Tests run:` 总数不变、CI 四个 job 全绿、覆盖率基线也没掉。这比写错断言更难发现——
# 断言错了至少有测试红，没被发现连报告里都没有它的名字。
#
# 判定：source 里含 @Test/@ParameterizedTest/@RepeatedTest/@TestFactory 的 test 类，文件名必须
# 匹配"实际生效的" surefire includes（且不在其 excludes 里）或 failsafe includes。
# 生效配置从 pom 里解析，不硬编码——哪天有人给 surefire 加 `**/*Spec.java`，脚本自动跟着认。
#
# 自检（任一条不满足即报错退出，防止"全部通过"是假的）：
#   1. 根 pom 解析不出 surefire/failsafe 插件 → 报错
#   2. 扫到的测试源文件少于 500 个 → 报错
#
# 用法：check-test-discovery.sh [--strict]

set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

strict=0
for arg in "$@"; do
    case "$arg" in
        --strict) strict=1 ;;
        --quiet) quiet=1 ;;
        --help|-h)
            awk 'NR>1 && /^#/ {sub(/^# ?/, ""); print; next} NR>1 {exit}' "$0"
            exit 0
            ;;
        *)
            echo "未知参数：${arg}（支持 --strict / --quiet）" >&2
            exit 2
            ;;
    esac
done
quiet=${quiet:-0}

python3 - "$strict" "$quiet" <<'PY'
import os, re, sys, glob
import xml.etree.ElementTree as ET

strict = sys.argv[1] == '1'
quiet = sys.argv[2] == '1'
NS = '{http://maven.apache.org/POM/4.0.0}'

def strip_ns(tag):
    return tag.split('}')[-1]

def find_all(elem, name):
    out = []
    for e in elem.iter():
        if strip_ns(e.tag) == name:
            out.append(e)
    return out

def plugin_cfg(pom_path, artifact_id):
    """返回 (includes, excludes) 列表；插件不存在返回 None。"""
    try:
        tree = ET.parse(pom_path)
    except ET.ParseError as e:
        return ('PARSE_ERROR', str(e))
    root = tree.getroot()
    for p in find_all(root, 'plugin'):
        aid = None
        for child in p:
            if strip_ns(child.tag) == 'artifactId':
                aid = (child.text or '').strip()
        if aid != artifact_id:
            continue
        includes, excludes = [], []
        for conf in p:
            if strip_ns(conf.tag) != 'configuration':
                continue
            for e in conf.iter():
                t = strip_ns(e.tag)
                if t == 'include' and e.text:
                    includes.append(e.text.strip())
                elif t == 'exclude' and e.text and e.text.strip().endswith('.java'):
                    excludes.append(e.text.strip())
        return (includes, excludes)
    return None

# ---- 1. 从根 pom 取生效配置 ----
root_pom = 'pom.xml'
sure = plugin_cfg(root_pom, 'maven-surefire-plugin')
if sure is None or sure[0] == 'PARSE_ERROR':
    print('自检失败：根 pom 里解析不到 maven-surefire-plugin（或 XML 解析失败），判定依据不成立', file=sys.stderr)
    sys.exit(1)
failsafe = plugin_cfg(root_pom, 'maven-failsafe-plugin')

SUREFIRE_DEFAULT_INC = ['**/Test*.java', '**/*Test.java', '**/*Tests.java', '**/*TestCase.java']
FAILSAFE_DEFAULT_INC = ['**/IT*.java', '**/*IT.java', '**/*ITCase.java']

sure_inc = sure[0] or SUREFIRE_DEFAULT_INC
sure_exc = sure[1]
if failsafe and failsafe[0] != 'PARSE_ERROR':
    fail_inc = failsafe[0] or FAILSAFE_DEFAULT_INC
    fail_exc = failsafe[1]
else:
    fail_inc, fail_exc = FAILSAFE_DEFAULT_INC, []

if not sure_inc and not fail_inc:
    print('自检失败：两个插件的 includes 都解析成空，判定依据不成立', file=sys.stderr)
    sys.exit(1)

def pat2re(p):
    # 逐字符转换：先认 "**/"，再认 "*"，否则 "*" 会把刚生成的 "(?:.*/)?" 里的星号也吃掉
    out, i = '', 0
    while i < len(p):
        if p.startswith('**/', i):
            out += '(?:.*/)?'; i += 3
        elif p[i] == '*':
            out += '[^/]*'; i += 1
        elif p[i] == '.':
            out += r'\.'; i += 1
        else:
            out += re.escape(p[i]); i += 1
    return re.compile('^' + out + '$')

sure_re = [pat2re(p) for p in sure_inc]
sure_ex_re = [pat2re(p) for p in sure_exc]
fail_re = [pat2re(p) for p in fail_inc]
fail_ex_re = [pat2re(p) for p in fail_exc]

def matched(path, inc, exc):
    if any(r.match(path) for r in exc):
        return False
    return any(r.match(path) for r in inc)

# ---- 2. 模块级覆盖（模块自己声明了 includes/excludes 时以模块为准） ----
module_poms = sorted(glob.glob('*/pom.xml'))
overridden = {}
for mp in module_poms:
    mod = mp.split('/')[0]
    s = plugin_cfg(mp, 'maven-surefire-plugin')
    f = plugin_cfg(mp, 'maven-failsafe-plugin')
    if (s and s[0] != 'PARSE_ERROR' and s[0]) or (f and f[0] != 'PARSE_ERROR' and f[0]):
        overridden[mod] = (s, f)

TEST_ANN = re.compile(r'@(Test|ParameterizedTest|RepeatedTest|TestFactory)\b')
bad = []
scanned = 0
for root, dirs, files in os.walk('.'):
    if '/target' in root or root.startswith('./.git') or '/src/test/java' not in root:
        continue
    for f in files:
        if not f.endswith('.java'):
            continue
        scanned += 1
        path = os.path.join(root, f).lstrip('./')
        src = open(path, encoding='utf-8', errors='ignore').read()
        if not TEST_ANN.search(src):
            continue
        mod = path.split('/')[0]
        if mod in overridden:
            s, fz = overridden[mod]
            inc = (s[0] if s and s[0] != 'PARSE_ERROR' and s[0] else sure_inc) + \
                  (fz[0] if fz and fz[0] != 'PARSE_ERROR' and fz[0] else fail_inc)
            exc = ((s[1] if s and s[0] != 'PARSE_ERROR' else []) +
                   (fz[1] if fz and fz[0] != 'PARSE_ERROR' else []))
            ok = matched(path, [pat2re(p) for p in inc], [pat2re(p) for p in exc])
        else:
            ok = matched(path, sure_re, sure_ex_re) or matched(path, fail_re, fail_ex_re)
        if not ok:
            bad.append(path)

if scanned < 500:
    print(f'自检失败：只扫到 {scanned} 个测试源文件（下限 500），路径规则可能失效了', file=sys.stderr)
    sys.exit(1)

if bad:
    if not quiet:
        for b in bad:
            print(f'  {b} 带测试注解，但文件名不在 surefire/failsafe 的拾取范围内（永远不会执行）')
    print(f'测试可发现性检查：{len(bad)} 个测试类永远不会被执行。')
    print('  修法：按本仓库约定命名——单测 `XxxTest`/`XxxTests`，集成测试 `XxxIT`（failsafe 只认 `*IT.java`）。')
    sys.exit(1 if strict else 0)

print(f'测试可发现性检查通过：{scanned} 个测试源文件，带测试注解的全部落在 surefire/failsafe 拾取范围内。')
PY
