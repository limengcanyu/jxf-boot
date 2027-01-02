#!/usr/bin/env bash
# 体检：删容器的范围守卫（第 24 项结构校验）。
#
# 为什么单独成一项：这台机器上同时有用户自己的容器（`asura-mysql`、`yc-*`、`yichen-*`），
# 也有多个仓库的构建在跑。清理脚本里一个 filter 写错——把 `label=org.testcontainers=true` 删掉、
# 改成按名字前缀 `--filter name=asura-`、或者图省事直接 `docker system prune -f`——
# 后果是**删掉别人的容器/卷**，不可逆，而且跟"测试是否通过"完全无关：四条 job 全绿，
# 事后才发现某个库没了。这种错误一次就不该有第二次机会，所以做成静态守卫。
#
# 判四件事（扫 scripts/*.sh 与 .github/workflows/*.yml，跳过注释行与 echo 提示行）：
#   1. `docker rm` 的参数必须来自 `docker ps … --filter "label=org.testcontainers=true"` 赋值的变量；
#      直接写 `docker rm -f $(docker ps -aq)`、字面容器名、或变量来源不明 → 报错。
#   2. `docker volume rm` 的参数必须来自 `dangling=true` 且 `^[0-9a-f]{64}$` 过滤过的变量
#      （匿名卷形态；具名卷可能是用户的数据卷，即使悬空也不动）。
#   3. 禁止全局清理：`docker system prune` / `container prune` / `volume prune` / `network prune`
#      一概报错——它们不看 label，会波及用户容器与卷。
#   4. 禁止按名字过滤后删除：出现 `--filter "name=` 就报错（名字前缀会匹配到用户容器）。
#
# 允许的只有 `docker image prune -f` / `docker builder prune -f`（悬空镜像与构建缓存，不碰容器），
# 且必须登记在 scripts/container-cleanup-allow.txt。
#
# 自检：扫到的删除类命令少于 2 条 → 报错（说明解析规则失效，脚本改了结构而这里没跟上）。
#
# 用法：check-container-cleanup-scope.sh [--strict] [--quiet]
# 退出码：0 合规；1 有越界风险；2 参数错误 / 自检失败。

set -uo pipefail
cd "$(dirname "$0")/.." || exit 2

strict=0
quiet=0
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

ALLOW="scripts/container-cleanup-allow.txt"
problems=0
report() {
    problems=$((problems + 1))
    [ "$quiet" -eq 1 ] || echo "  $1"
}

python3 - "$ALLOW" > /tmp/ccs-out.$$ 2>&1 <<'PY'
import glob, os, re, sys

allow_path = sys.argv[1]
allowed = set()
if os.path.exists(allow_path):
    for line in open(allow_path, encoding='utf-8'):
        line = line.strip()
        if line and not line.startswith('#'):
            allowed.add(line.split('\t')[0])

files = sorted(glob.glob('scripts/*.sh')) + sorted(glob.glob('.github/workflows/*.yml'))
DANGEROUS = ('system prune', 'container prune', 'volume prune', 'network prune')
PRUNE_OK = ('image prune', 'builder prune')

problems = []
scanned_deletions = 0

for path in files:
    # 本脚本自己的正文里有反例说明（"把 filter 删掉会怎样"），不参与判定
    if os.path.basename(path) == 'check-container-cleanup-scope.sh':
        continue
    lines = open(path, encoding='utf-8', errors='ignore').read().split('\n')
    # 收集本文件里 NAME=$(...) 形式的单行赋值，供"参数来源"判定
    assigns = {}
    for line in lines:
        m = re.match(r'\s*([A-Za-z_][A-Za-z0-9_]*)=\$\((.*)\)\s*$', line)
        if m:
            assigns[m.group(1)] = m.group(2)
    for idx, raw in enumerate(lines, 1):
        stripped = raw.strip()
        if not stripped or stripped.startswith('#'):
            continue
        # echo / say 之类只是在打印建议命令，不执行；以引号开头的行是多行字符串的续行（同样是文案）
        if re.match(r'(echo|say|printf|echo_line)\b', stripped):
            continue
        if stripped[0] in ("'", '"'):
            continue
        m = re.search(r'docker\s+(rmi|rm|volume\s+rm|(?:system|container|volume|network|image|builder)\s+prune)\b(.*)$', raw)
        if not m:
            continue
        verb = re.sub(r'\s+', ' ', m.group(1)).strip()
        rest = m.group(2)
        scanned_deletions += 1
        where = f'{path}:{idx}'
        # 3) 全局清理
        if verb in ('system prune', 'container prune', 'volume prune', 'network prune'):
            problems.append(f'{where} 出现 `docker {verb}`——它不看 label，会波及用户容器/卷，一律不许')
            continue
        # 4) 按名字过滤
        if re.search(r'--filter[= ]+"?name=', raw):
            problems.append(f'{where} 用 `--filter name=` 选容器——名字前缀会匹配到用户容器（asura-mysql / yc-* / yichen-*）')
            continue
        # image / builder prune：允许但必须登记
        if verb in PRUNE_OK:
            if where not in allowed and verb not in allowed:
                problems.append(f'{where} 出现 `docker {verb}`，未在 {allow_path} 登记')
            continue
        # 1) docker rm 参数来源
        if verb in ('rm', 'rmi'):
            vars_used = re.findall(r'\$\{?([A-Za-z_][A-Za-z0-9_]*)', rest)
            if not vars_used:
                problems.append(f'{where} `docker {verb}{rest.split("|")[0][:40]}` 直接删字面量/命令替换，没有经过 label 过滤的变量')
                continue
            ok = False
            for v in vars_used:
                src = assigns.get(v, '')
                if 'ps ' in src or 'ps -' in src:
                    if 'label=org.testcontainers=true' in src:
                        ok = True
            if not ok:
                problems.append(f'{where} `docker {verb}` 的参数（{"$" + vars_used[0]}）不是由 `--filter "label=org.testcontainers=true"` 得到的')
            continue
        # 2) volume rm 参数来源
        if verb == 'volume rm':
            vars_used = re.findall(r'\$\{?([A-Za-z_][A-Za-z0-9_]*)', rest)
            if not vars_used:
                problems.append(f'{where} `docker volume rm` 直接删字面量，没有经过 dangling+64 位十六进制过滤')
                continue
            ok = False
            for v in vars_used:
                src = assigns.get(v, '')
                if 'dangling=true' in src and '0-9a-f]{64}' in src:
                    ok = True
            if not ok:
                problems.append(f'{where} `docker volume rm` 的参数（{"$" + vars_used[0]}）不是 dangling + 64 位十六进制过滤过的匿名卷')

MIN_DELETIONS = 2
if scanned_deletions < MIN_DELETIONS:
    print(f'__SELFTEST__ 只解析到 {scanned_deletions} 条删除类 docker 命令（下限 {MIN_DELETIONS}），解析规则可能失效了')
    sys.exit(3)

for p in problems:
    print(p)
print(f'__SUMMARY__ {scanned_deletions}')
PY
rc=$?
grep -v '^__SELFTEST__' /tmp/ccs-out.$$ 2>/dev/null | grep -v '^__SUMMARY__' | grep -v '^$' \
    | while IFS= read -r line; do
        [ "$quiet" -eq 1 ] || echo "  $line"
    done
# 上面是管道（子 shell），计数另取一次；grep -vc 无匹配时退出码 1，所以不能用 `|| echo 0`
problems=$(grep -vc '^__\(SELFTEST\|SUMMARY\)__' /tmp/ccs-out.$$ 2>/dev/null)
problems=${problems:-0}
scanned=$(grep -o '__SUMMARY__ [0-9]*' /tmp/ccs-out.$$ | awk '{print $2}')
selftest=$(grep -o '__SELFTEST__.*' /tmp/ccs-out.$$ | head -1)
rm -f /tmp/ccs-out.$$

if [ -n "$selftest" ]; then
    echo "自检失败：${selftest#__SELFTEST__ }" >&2
    exit 2
fi

if [ "${problems:-0}" -gt 0 ]; then
    echo "容器清理范围检查：${scanned:-0} 条删除类命令里有 ${problems} 条越界风险。"
    echo "  只有两种删法是允许的：带 --filter \"label=org.testcontainers=true\" 取到的容器（rm -fv），"
    echo "  和 dangling + ^[0-9a-f]{64}\$ 的匿名卷。system/container/volume/network prune 与 --filter name= 一律不许。"
    [ "$strict" -eq 1 ] && exit 1
    exit 0
fi

[ "$quiet" -eq 1 ] || echo "容器清理范围检查通过：${scanned:-0} 条删除类命令都限定在本仓 label 与匿名卷范围内。"
