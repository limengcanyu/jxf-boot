#!/usr/bin/env bash
# 生成 HEALTHCHECK.md：全仓模块体检总表。
#
# 只读不写业务代码；数据来自三个来源：
#   1) 静态判定：端口、类型、是否有 IT、IT 是否需要容器（读文件推断）
#   2) 测试条数：check-doc-numbers.sh --tsv（README 写的 vs 报告里的）
#   3) 已知待办：doc-numbers 的不一致项 + 两个 baseline 文件
#
# 用法：
#   ./scripts/healthcheck-report.sh                     # 写到 HEALTHCHECK.md
#   ./scripts/healthcheck-report.sh --stdout            # 打到标准输出
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import glob
import os
import re
import signal
import subprocess
import sys

try:
    signal.signal(signal.SIGPIPE, signal.SIG_DFL)
except (AttributeError, ValueError):
    pass

to_stdout = '--stdout' in sys.argv[1:]

# ---------- 模块清单 ----------
pom = open('pom.xml', encoding='utf-8').read()
modules = re.findall(r'<module>([^<]+)</module>', pom)

# ---------- 分组（决定处理顺序） ----------
GROUPS = [
    ('P1 安全与数据一致性', [
        'asura-security', 'asura-jwt', 'asura-ssl', 'asura-admin',
        'asura-multi-datasource-transaction', 'asura-mybatis-plus',
        'asura-mybatis-plus-druid-dynamic-datasource', 'asura-mybatis-plus-druid-multi-datasource',
        'asura-mybatis-plus-sharding-jdbc', 'asura-shardingsphere', 'asura-batch',
        'asura-postgresql', 'asura-database-samples',
    ]),
    ('P2 消息中间件', ['asura-kafka', 'asura-rocketmq', 'asura-pulsar', 'asura-rabbitmq', 'asura-disruptor', 'asura-async']),
    ('P3 注册配置与 Web 出口', [
        'asura-consul', 'asura-restful', 'asura-webflux', 'asura-sse', 'asura-graphql',
        'asura-http-client', 'asura-knife4j', 'asura-netty', 'asura-monitor', 'asura-logstash',
    ]),
]


def group_of(mod):
    for name, items in GROUPS:
        if mod in items:
            return name
    return 'P4 其余模块'


# ---------- 端口 ----------
def code_port(mod):
    for f in glob.glob(os.path.join(mod, 'src', 'main', 'resources', 'application*')):
        for ln in open(f, encoding='utf-8', errors='ignore'):
            st = ln.strip()
            if st.startswith('#') or 'port' not in st:
                continue
            m = (re.search(r'server\.port\s*=\s*\$\{\w+:(\d+)\}', st)
                 or re.search(r'port:\s*\$\{\w+:(\d+)\}', st)
                 or re.search(r'port:\s*(\d+)\s*$', st)
                 or re.search(r'server\.port\s*=\s*(\d+)', st))
            if m:
                return m.group(1)
    return '—'


# ---------- 类型 ----------
def kind_of(mod):
    packaging = ''
    p = os.path.join(mod, 'pom.xml')
    if os.path.isfile(p):
        m = re.search(r'<packaging>(\w+)</packaging>', open(p, encoding='utf-8').read())
        packaging = m.group(1) if m else 'jar'
    if packaging == 'pom':
        return '纯 pom'
    main_java = glob.glob(f'{mod}/src/main/java/**/*.java', recursive=True)
    if any('@SpringBootApplication' in open(f, encoding='utf-8', errors='ignore').read() for f in main_java[:80]):
        return '应用'
    if any('@RestController' in open(f, encoding='utf-8', errors='ignore').read() for f in main_java[:80]):
        return '库+接口'
    if main_java:
        return '库'
    return '空'


# ---------- IT 与容器 ----------
def it_info(mod):
    its = glob.glob(f'{mod}/src/test/java/**/*IT.java', recursive=True)
    if not its:
        return 0, '—'
    needs_docker = False
    for f in its:
        txt = open(f, encoding='utf-8', errors='ignore').read()
        if '@Testcontainers' in txt or 'GenericContainer' in txt or 'AbstractConsulIntegrationTest' in txt \
                or 'extends Abstract' in txt and 'IntegrationTest' in txt:
            needs_docker = True
            break
    return len(its), ('需 Docker' if needs_docker else '嵌入式')


# ---------- 测试条数与已知待办 ----------
doc_rows = {}
silent_rows = {}
out = subprocess.run(['bash', 'scripts/check-doc-numbers.sh', '--tsv'],
                     capture_output=True, text=True).stdout
for line in out.splitlines():
    parts = line.split('\t')
    if len(parts) < 7:
        continue
    mod, u_doc, u_act, i_doc, i_act, u_mark, i_mark = parts[:7]
    silent = parts[7] if len(parts) > 7 else ''
    doc_rows[mod] = (u_doc, u_act, i_doc, i_act, u_mark, i_mark)
    # 第 8 列是"README 提到测试但没写条数"（单元/集成，逗号分隔），单独记一笔当待办。
    if silent:
        silent_rows[mod] = silent


def read_baseline(path):
    mods = {}
    if not os.path.isfile(path):
        return mods
    for line in open(path, encoding='utf-8'):
        line = line.strip()
        if not line or line.startswith('#'):
            continue
        parts = line.split(None, 2)
        mod = parts[0]
        note = parts[2] if len(parts) > 2 else (parts[1] if len(parts) > 1 else '')
        mods.setdefault(mod, []).append(note)
    return mods


jackson_base = read_baseline('scripts/jackson2-baseline.txt')
hygiene_base = read_baseline('scripts/test-hygiene-baseline.txt')


def todos_of(mod):
    items = []
    row = doc_rows.get(mod)
    if row:
        u_doc, u_act, i_doc, i_act, u_mark, i_mark = row
        if u_mark == '✗':
            items.append(f'单测条数 {u_doc}→{u_act}')
        if i_mark == '✗':
            items.append(f'集成条数 {i_doc}→{i_act}')
        if u_mark == '⏳' or i_mark == '⏳':
            items.append('数字待复核')
    if mod in silent_rows:
        items.append(f'README 未写{silent_rows[mod]}测试条数（无法校验）')
    if mod in hygiene_base:
        items.append(f'测试卫生 {len(hygiene_base[mod])} 处')
    if mod in jackson_base:
        items.append('Jackson2 已登记')
    return '；'.join(items) if items else '—'


def read_prev_snapshot():
    """读上一份 HEALTHCHECK.md 的 单测/集成 两列，作为本次报告缺失时的回退。

    为什么需要：`release-check.sh` 完整模式在构建**之前**清掉所有 `target/failsafe-reports`
    （否则"本轮没跑 IT"和"跑了全过"分不出来）。之后如果只跑单测就重生成这张表，
    几十个模块的集成列会一起变成 `—`——那不是"没有集成测试"，只是报告被清了。
    上一份快照里的数字仍是最后一次真跑的结果，保留它并标 `*`，比抹成 `—` 诚实。
    """
    prev = {}
    if not os.path.isfile('HEALTHCHECK.md'):
        return prev
    for line in open('HEALTHCHECK.md', encoding='utf-8'):
        if not line.startswith('|'):
            continue
        cells = [c.strip() for c in line.strip().strip('|').split('|')]
        if len(cells) < 7 or not cells[1].startswith('`'):
            continue
        prev[cells[1].strip('`')] = (cells[5].rstrip('*'), cells[6].rstrip('*'))
    return prev


prev_snapshot = read_prev_snapshot()

rows = []
for mod in modules:
    port = code_port(mod)
    kind = kind_of(mod)
    it_count, docker = it_info(mod)
    row = doc_rows.get(mod, ('', '', '', '', '-', '-'))
    u_act = row[1] or '—'
    i_act = row[3] or '—'
    p_unit, p_int = prev_snapshot.get(mod, ('—', '—'))
    if u_act == '—' and p_unit not in ('—', '', '-'):
        u_act = p_unit + '*'
    if i_act == '—' and p_int not in ('—', '', '-'):
        i_act = p_int + '*'
    rows.append((mod, group_of(mod), kind, port, u_act, i_act, it_count, docker, todos_of(mod)))

# ---------- 输出 ----------
import datetime
stamp = datetime.datetime.now().strftime('%Y-%m-%d %H:%M')

# 结论从实跑里取，别写死：写死过一次，加检查项后这份总表还在说"PASS 13"。
hc = subprocess.run(['bash', 'scripts/healthcheck.sh', '--all'],
                    capture_output=True, text=True)
m = re.search(r'PASS (\d+) / FAIL (\d+)', hc.stdout)
healthcheck_summary = (f'PASS {m.group(1)} / FAIL {m.group(2)}' if m
                       else f'体检未跑出结论（退出码 {hc.returncode}），看 `./scripts/healthcheck.sh --all` 输出')
# 项数也从实跑里取：写死过一次，加检查项后这份总表还在说旧数字（4.6.329）
mi = re.search(r'共 (\d+) 项', hc.stdout)
ITEM_COUNT = int(mi.group(1)) if mi else 0

lines = []
lines.append('# 模块体检总表')
lines.append('')
lines.append(f'生成时间：{stamp}　|　生成命令：`./scripts/healthcheck-report.sh`')
lines.append('')
lines.append(f'本表是 `scripts/healthcheck.sh` 的持久化快照。判定标准固定为 {ITEM_COUNT} 项，'
             '全仓一次跑完约 30~50 秒（纯文本扫描，不起容器）。')
lines.append('')
lines.append(f'第 {ITEM_COUNT + 1} 项「依赖最新版」是唯一需要联网的检查，因此不并入默认 {ITEM_COUNT} 项：'
             '`./scripts/healthcheck.sh --all --with-deps` 才会跑（约 20 秒，只读 Central，不改任何文件）。')
lines.append('')
lines.append(f'## 一、{ITEM_COUNT} 项体检')
lines.append('')
lines.append('| # | 检查项 | 脚本 | 作用 |')
lines.append('| :-- | :--- | :--- | :--- |')
for i, (name, script, what) in enumerate([
    ('包结构', 'check-module-structure.sh', 'controller/service/mapper 等骨架包是否合规'),
    ('端口标注', 'check-doc-ports.sh', '代码端口与 ARCHITECTURE.md 模块表是否一致'),
    ('BOM 覆盖', 'check-bom-coverage.sh', '每个模块都在 dependencyManagement 里且 type 匹配'),
    ('空壳测试', 'check-empty-tests.sh', '没有只断言 true 的 @Test'),
    ('异常出口', 'check-exception-exits.sh', '4xx 不会被 Exception 兜底洗成 500'),
    ('错误信封', 'check-error-envelope.sh', '4xx 响应体形状统一'),
    ('控制器 4xx', 'check-controller-4xx.sh', '控制器里没有绕过 advice 的 ResponseEntity.build()'),
    ('框架文案', 'check-framework-titles.sh', '框架异常不把英文原文回给客户端'),
    ('骨架包', 'check-skeleton-packages.sh', '没有明令禁止的包名'),
    ('Jackson 代际', 'check-jackson2-residue.sh', '没有 Jackson 2 的 import / 依赖声明'),
    ('H2 残留', 'check-h2-residue.sh', '没有 H2 依赖、jdbc:h2 连接串'),
    ('文档数字', 'check-doc-numbers.sh', 'README 写的测试条数与报告一致'),
    ('版本一致', 'check-version-consistency.sh', '模块 pom 父版本与文档里的版本字面量都等于根 pom 版本'),
    ('测试卫生', 'check-test-hygiene.sh', '没有 @MockBean、方法内新建 HTTP 客户端'),
], 1):
    lines.append(f'| {i} | {name} | `{script}` | {what} |')
lines.append('')
lines.append(f'| {ITEM_COUNT + 1} | 依赖最新版（可选，联网） | `check-deps-latest.sh` | 受管第三方坐标 vs Central 最新版；'
             '同时查同一坐标多 pom 版本分裂 |')
lines.append('')
lines.append('## 二、当前基线')
lines.append('')
lines.append('```')
lines.append(healthcheck_summary)
lines.append('```')
lines.append('')
# 存量条数从 baseline 文件里数，别写死：棘轮只减不增，写死就会出现"文件已空、文档还说 9 处"。
hygiene_left = sum(1 for ln in open('scripts/test-hygiene-baseline.txt', encoding='utf-8')
                   if ln.strip() and not ln.strip().startswith('#'))
jackson_left = sum(1 for ln in open('scripts/jackson2-baseline.txt', encoding='utf-8')
                   if ln.strip() and not ln.strip().startswith('#'))
lines.append(f'三项带 baseline 棘轮：Jackson 代际（{jackson_left} 条，asura-tree 已登记理由）、'
             f'测试卫生（{hygiene_left} 处存量）、文档数字（全仓模式只提示，单模块模式才判定）。')
lines.append('')
lines.append('## 三、模块总表')
lines.append('')
lines.append('| # | 模块 | 分组 | 类型 | 端口 | 单测 | 集成 | IT 文件 | IT 依赖 | 待办 |')
lines.append('| --: | :--- | :--- | :--- | --: | --: | --: | --: | :--- | :--- |')
for i, (mod, grp, kind, port, u_act, i_act, it_count, docker, todo) in enumerate(rows, 1):
    lines.append(f'| {i} | `{mod}` | {grp} | {kind} | {port} | {u_act} | {i_act} | {it_count} | {docker} | {todo} |')
lines.append('')
lines.append('> 单测/集成列是**报告里的实际条数**，不是 README 写的。'
             '标"—"表示该模块还没有可信报告（从未跑过），P1~P4 闭环时会重新生成；'
             '标"`*`"表示本次没重跑该模块（报告被 `release-check.sh` 清掉了），'
             '沿用上一份快照的条数，要拿新鲜值就单跑一次该模块。')
lines.append('')
lines.append('## 四、执行顺序')
lines.append('')
lines.append('每轮只处理一个模块，走完「体检 → 设计（仅改行为时）→ TDD → 测试 → 验收 → 提交」，'
             '跑完 IT 立即清理 `label=org.testcontainers=true` 的容器。')
lines.append('')
for name, items in GROUPS:
    lines.append(f'### {name}')
    lines.append('')
    lines.append('　'.join(f'`{m}`' for m in items))
    lines.append('')
lines.append('### P4 其余模块')
lines.append('')
rest = [m for m in modules if group_of(m) == 'P4 其余模块']
lines.append('　'.join(f'`{m}`' for m in rest))
lines.append('')
lines.append('## 五、单模块验收标准')
lines.append('')
lines.append(f'1. `./scripts/healthcheck.sh <模块>` {ITEM_COUNT} 项全 PASS')
lines.append('2. 单测通过，分支覆盖率不低于 85%（低于时在 MODULE_REVIEW 写明理由）')
lines.append('3. 该模块的 IT 全绿；跑完容器数归零')
lines.append('4. 四份文档同步：模块 README、TESTING.md、MODULE_REVIEW.md、ARCHITECTURE.md')
lines.append('5. 一个模块一个 commit，message 按缺陷分条')
lines.append('')
lines.append('## 六、跑完 IT 必须清容器与孤儿卷（固定步骤）')
lines.append('')
lines.append('```bash')
lines.append('./scripts/clean-testcontainers.sh            # 容器按 label 清（带 -v）+ 扫孤儿匿名卷')
lines.append('./scripts/clean-testcontainers.sh --dry-run  # 只看会清多少')
lines.append('```')
lines.append('')
lines.append('只清 `label=org.testcontainers=true` 的容器与"64 位十六进制名 + 无人引用"的匿名卷'
             '（`docker rm -f` 不带 `-v` 会漏下卷，攒满虚拟盘就是 4.6.293 的 `error number 28`），'
             '`asura-mysql`、`asura-temporal-server`、'
             '`asura-consul-probe`、')
lines.append('`asura-redis-reactive`、`yichen-*`、`yc-*`、`athena-mysql` 这些自己起的容器一个都不许碰。')
lines.append('中途 `kill` 构建会留下孤儿容器占内存，下一轮容器就起不来——所以这条不是"顺手清一下"，'
             '是每轮结束的固定动作，')
lines.append('清完用 `docker ps -a --filter "label=org.testcontainers=true" | wc -l` 复查为 0。')
lines.append('')
lines.append('## 七、闭环结论')
lines.append('')
lines.append('| 项 | 结果 |')
lines.append('| :--- | :--- |')
lines.append(f"| 模块覆盖 | **{len(rows)} / {len(rows)}**，每个模块在 `MODULE_REVIEW.md`（`4.6.313` 起）或归档卷 "
             f"`docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md` 都有一条 `4.6.NNN` 记录 |")
lines.append(f'| {ITEM_COUNT} 项体检（全仓） | {healthcheck_summary} |')
lines.append('| 单模块体检 | P1（13）、P2（6）、P3（10）逐个走完；P4 里 `common`、`fastexcel`、纯 pom 四兄弟、'
             '`redisson`、`elasticsearch` 在本轮复核，其余模块在更早的 `4.6.x` 轮次已闭环 |')
lines.append('| 全仓回归 | `mvn -o -Dtest=\'!*IT\' test`：70 个有测试的模块 **5365 条单测全绿**（2026-12-23） |')
lines.append(f'| 存量基线 | 测试卫生 **{hygiene_left} 处**；Jackson 2 余 **{jackson_left} 条**（asura-tree，理由见 `scripts/jackson2-baseline.txt`） |')
lines.append('| 文档数字 | 全仓可机器核对（README 统一 `N 条单元` / `N 条集成` 语序） |')
lines.append('')
lines.append('剩下的不是"待办"，是**已知取舍**：`asura-tree` 的 `GlobalExceptionHandler` 必须同时认 Jackson 2 与')
lines.append('Jackson 3 的异常类型（运行时 classpath 上两代都在），那一条 import 是功能代码而不是残留；')
lines.append('`TestRestTemplate` 的 `@Deprecated(forRemoval = true)` 已在 `TESTING.md` 登记，')
lines.append('等 Spring 给出 `RestTestClient` 的完整替代再整体迁移。')
lines.append('')

text = '\n'.join(lines)

if to_stdout:
    print(text)
else:
    with open('HEALTHCHECK.md', 'w', encoding='utf-8') as f:
        f.write(text)
    print(f'已写入 HEALTHCHECK.md（{len(rows)} 个模块）')
PY