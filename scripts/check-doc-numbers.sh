#!/usr/bin/env bash
# 文档数字一致性检查：README 里写的"N 条单元测试 / N 条集成测试"必须和实际报告对得上。
#
# 背景：这个仓库每轮改动都要同步 README 的测试条数与覆盖率数字，全靠手改。
# 手改必然漂移：加了两条测试忘了改数字、删了测试数字还留着，
# 读者看到的"73 条"其实是两个月前的事实。文档里最不该错的恰恰是这种可校验的硬数字。
#
# 判定：
#   1) README 里 `N 条单元` 与实际 surefire-reports/*.xml 的 tests 总数对比
#   2) README 里 `N 条集成` 与实际 failsafe-reports/*.xml 的 tests 总数对比
#   3) README 内部同一口径出现两个不同数字 -> 文档自相矛盾
#   4) 报告文件的 mtime 早于模块 src 下最新改动 -> 标注"报告可能过期"（不算失败）
#
# 只对比"两边都有"的情况：README 没写数字、或测试没跑过（无报告），都算 SKIP。
# 报告过期时同样只提示不判失败——过期报告里的数字本身就是错的，
# 拿它去判 README 对不对毫无意义。要拿到可信数字，先删报告目录重跑：
#   rm -rf <模块>/target/surefire-reports <模块>/target/failsafe-reports
#   （根本原因是 surefire 不清理已删除测试类的旧 XML，求和会把它们算进去）
#
# 4.6.336 补的空洞：这份检查在 CI 上原本是**空转**的。
#   structure job 跑 `healthcheck.sh --all` 时是干净 checkout，一个 target/ 都没有，
#   于是每个模块都落到"未跑测试"的 SKIP 分支，最后照样打印"文档数字与实际测试条数一致"、
#   退出码 0——看着在守，实际一条数字都没比对过；而 CI 是唯一对 push/PR 强制的门禁。
#   `--require-reports` 就是给这种场景用的：README 写了条数、模块有测试源码，
#   却拿不到报告，就判失败，不许把"没核对"说成"一致"。CI 的 full job 在 verify 之后带它跑。
#
# 用法：
#   ./scripts/check-doc-numbers.sh                 # 全仓报告
#   ./scripts/check-doc-numbers.sh --strict        # 数字不一致即退出码 1
#   ./scripts/check-doc-numbers.sh --require-reports
#                                                  # 报告缺失也算失败（CI 用，本地别用）
#   ./scripts/check-doc-numbers.sh asura-kafka      # 只看某几个模块
#
# 退出码：0 一致（或报告模式）；1 有不一致（仅 --strict）。
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT" || exit 2

exec python3 - "$@" <<'PY'
import glob
import os
import re
import sys

# 两种语序都要认：`61 条单元测试`（多数模块）与`单元测试 94 条`（asura-redis 这类）。
# 只认前者时，后者会被当成"README 没写数字"而静默跳过——44 个模块里就有 4 个因此长期没被校验。
UNIT = re.compile(r'(\d+)\s*条单元')
UNIT_REV = re.compile(r'单元测试?\s*(\d+)\s*条')
INTEG = re.compile(r'(\d+)\s*条集成')
INTEG_REV = re.compile(r'集成测试?\s*(\d+)\s*条')
TESTS_ATTR = re.compile(r'<testsuite[^>]*?\btests="(\d+)"')
# 文档里的"模块数"只认**明确断言总数**的两种写法，避免把"黑名单 71 个模块""其中 74 个模块"
# 这类子集/历史口径误判成漂移：
#   - `N 个子模块`（"子模块"本身就指全体）
#   - `全部 N 个模块`（把根依赖硬塞给谁时常用这个说法）
# `N 个 pom.xml` 指全仓 pom 文件数（含根），与子模块数差 1，混着写就会自相矛盾。
MODULE_CNT = re.compile(r'(\d+)\s*个子模块|全部\s*(\d+)\s*个模块')
POM_CNT = re.compile(r'(\d+)\s*个\s*pom\.xml')
DOC_FILES = ['README.md', 'ARCHITECTURE.md', 'PROJECT_CONTEXT.md', 'AGENTS.md']

args = sys.argv[1:]
strict = '--strict' in args
require_reports = '--require-reports' in args
targets = [a for a in args if not a.startswith('-')]
is_full_scan = not targets

modules = targets or sorted(
    d for d in os.listdir('.')
    if d.startswith('asura-') and os.path.isdir(d)
)


# 体检项数：`healthcheck.sh` 跑多少项，文档就必须写多少项。
# 这个数字原先有 5 处副本（脚本头注释、脚本输出、TESTING、AGENTS、HEALTHCHECK 生成物），
# 4.6.328 加第 13 项时全靠手改，漏一处就是"文档说 13、实际跑 14"。
# 真值从脚本里数，不写第二份。
HC_PATTERNS = [
    ('TESTING.md', r'## 10\. 模块体检：(\d+) 项与一条命令', '§10 标题'),
    ('TESTING.md', r'^### (\d+) 项$', '§10 表格小标题'),
    ('TESTING.md', r'全仓 (\d+) 项', '怎么跑：全仓'),
    ('TESTING.md', r'该模块 (\d+) 项', '怎么跑：单模块'),
    ('TESTING.md', r'\| L1 \| (\d+) 项静态', '§6 三档表'),
    ('TESTING.md', r'healthcheck\.sh <模块>` (\d+) 项全 PASS', '单模块验收标准'),
    ('TESTING.md', r'等 (\d+) 项', '§11 发版闸门表'),
    ('AGENTS.md', r'L1 (\d+) 项', '§3 注释'),
    ('AGENTS.md', r'PASS (\d+) / FAIL 0', '§3 必过判据'),
    ('HEALTHCHECK.md', r'判定标准固定为 (\d+) 项', '生成物头部'),
    ('HEALTHCHECK.md', r'## 一、(\d+) 项体检', '生成物小节'),
    ('HEALTHCHECK.md', r'(\d+) 项体检（全仓）', '生成物结论表'),
]


def healthcheck_item_count():
    """数 healthcheck.sh 全仓分支里真正会跑的 run_check 条数（不含 --with-deps 那条）。

    文件里有两个 `if [[ -z "$MODULE" ]]`：第一个只决定表头怎么写（里面没有 run_check），
    第二个才是真正跑检查的分支。取 run_check 最多的那一块，避免被表头块骗成 0 项。
    """
    blocks, cur, in_deps = [], None, False
    for line in open('scripts/healthcheck.sh', encoding='utf-8'):
        if line.startswith('if [[ -z "$MODULE" ]]; then'):
            cur, in_deps = [], False
            continue
        if cur is None:
            continue
        if line.startswith('else') or line.startswith('fi'):
            blocks.append(cur)
            cur = None
            continue
        if 'if [[ $WITH_DEPS -eq 1 ]]' in line:
            in_deps = True
        elif in_deps and line.strip() == 'fi':
            in_deps = False
        elif line.strip().startswith('run_check') and not in_deps:
            cur.append(line)
    blocks.append(cur or [])
    return max(len(b) for b in blocks)


def check_healthcheck_items():
    want = healthcheck_item_count()
    problems, checked, unseen = [], 0, []
    cache = {}
    for doc, pat, label in HC_PATTERNS:
        if not os.path.isfile(doc):
            continue
        cache.setdefault(doc, open(doc, encoding='utf-8').read().splitlines())
        hits = 0
        for lineno, line in enumerate(cache[doc], 1):
            for m in re.finditer(pat, line):
                hits += 1
                checked += 1
                if int(m.group(1)) != want:
                    problems.append(f'{doc}:{lineno} {label}写 {m.group(1)} 项，'
                                    f'healthcheck.sh 实际 {want} 项')
        if hits == 0:
            unseen.append(f'{doc}（{label}）')
    return want, problems, checked, unseen

def count_tests(pattern, module, want_it):
    """返回 (tests 总数, 有效报告数, 最新 mtime, 孤儿报告数)。

    两个陷阱，都会让数字虚高：
    1) surefire 不清理已删除/改名测试类的旧 XML —— 按类名反查 src/test/java，
       找不到源文件的就是孤儿，不计入。
    2) 手工执行 `-Dtest='*IT' verify` 时 surefire 也跑 IT，报告混进
       surefire-reports —— 所以必须按类名 `IT` 后缀区分，单测只数非 IT 类。
       asura-kafka 就是这样从 88 虚高到"真实 73"的。
    """
    total = 0
    files = 0
    newest = 0.0
    orphans = 0
    for f in glob.glob(pattern):
        cls = os.path.basename(f)[5:-4]
        # 嵌套测试类的报告文件名是 Outer$Inner，源文件只有 Outer.java
        outer = cls.split('$')[0]
        src = os.path.join(module, 'src', 'test', 'java', outer.replace('.', '/') + '.java')
        if not os.path.isfile(src):
            orphans += 1
            continue
        if outer.split('.')[-1].endswith('IT') != want_it:
            continue
        try:
            head = open(f, encoding='utf-8', errors='ignore').read(4000)
        except OSError:
            continue
        m = TESTS_ATTR.search(head)
        if m:
            total += int(m.group(1))
        files += 1
        newest = max(newest, os.path.getmtime(f))
    return total, files, newest, orphans


def newest_source(module):
    newest = 0.0
    for root, _, files in os.walk(os.path.join(module, 'src')):
        for n in files:
            if n.endswith(('.java', '.yml', '.yaml', '.properties')):
                newest = max(newest, os.path.getmtime(os.path.join(root, n)))
    return newest


rows = []
problems = []
# --require-reports 专用：该有报告却没有的模块。单独放，因为全仓模式下
# problems 里的"条数不一致"只作线索（报告可能陈旧），而这批问题必须判红。
report_problems = []


def count_root_modules():
    txt = open('pom.xml', encoding='utf-8').read()
    return len(re.findall(r'<module>', txt))


def count_all_poms():
    n = 0
    for root, dirs, files in os.walk('.'):
        dirs[:] = [d for d in dirs if d not in ('target', '.git', 'node_modules', 'build')]
        if 'pom.xml' in files:
            n += 1
    return n


# 模块数是全仓常量，与报告新旧无关，可以硬判（不像测试条数会被陈旧的报告骗）。
actual_modules = count_root_modules()
actual_poms = count_all_poms()
count_rows = []       # (文档, 行号, 原文, 期望值)
count_problems = []
for doc in DOC_FILES:
    if not os.path.isfile(doc):
        continue
    with open(doc, encoding='utf-8', errors='ignore') as fh:
        for lineno, line in enumerate(fh, 1):
            for m in MODULE_CNT.finditer(line):
                got = int(m.group(1) or m.group(2))
                count_rows.append((doc, lineno, m.group(0)))
                if got != actual_modules:
                    count_problems.append(
                        f'{doc}:{lineno} 写「{m.group(0)}」，根 POM 是 {actual_modules} 个 <module>')
            for m in POM_CNT.finditer(line):
                got = int(m.group(1))
                count_rows.append((doc, lineno, m.group(0)))
                if got != actual_poms:
                    count_problems.append(
                        f'{doc}:{lineno} 写「{m.group(0)}」，全仓是 {actual_poms} 个 pom.xml')

# 条目编号：MODULE_REVIEW.md 的 `### 4.6.N` 必须唯一。重号会让"编号只增不改"这条纪律失效——
# 引用"见 4.6.252"时读者不知道该看哪条（历史上真出现过两条 4.6.252、两条 4.6.254，
# 还有一整条 4.6.214 被整段复制粘贴）。补号允许 `4.6.252a` 这种后缀，但同号同后缀只许一次。
# 4.6.313 起正文拆成"主文件（新条目）+ docs/history/ 归档卷"，两处必须一起扫，
# 否则重号可以从归档里"绕过去"。
REVIEW_ID = re.compile(r'^### (4\.6\.\d+[a-z]?)')
review_files = ['MODULE_REVIEW.md'] + sorted(glob.glob(os.path.join('docs', 'history', 'MODULE_REVIEW-*.md')))
review_ids = []
review_dup = []
for review_file in review_files:
    if not os.path.isfile(review_file):
        continue
    with open(review_file, encoding='utf-8', errors='ignore') as fh:
        for lineno, line in enumerate(fh, 1):
            m = REVIEW_ID.match(line)
            if not m:
                continue
            rid = m.group(1)
            if rid in review_ids:
                review_dup.append(f'{review_file}:{lineno} 条目编号重复「### {rid}」')
            review_ids.append(rid)

for mod in modules:
    readme = os.path.join(mod, 'README.md')
    if not os.path.isfile(readme):
        continue
    text = open(readme, encoding='utf-8', errors='ignore').read()

    doc_unit = sorted({int(x) for x in UNIT.findall(text)} | {int(x) for x in UNIT_REV.findall(text)})
    doc_int = sorted({int(x) for x in INTEG.findall(text)} | {int(x) for x in INTEG_REV.findall(text)})

    # "提到测试但一个数字都没给"要显式记一笔：这类 README 看起来写了测试，实际无从校验，
    # 静默跳过等于数字永远没人管（asura-webflux 就是 102 条对不上 105 条却长期没被发现）。
    # 纯 POM 聚合模块（asura-bom / *-deps / asura-database-samples 这类）没有测试代码，
    # README 提一句"单元测试"是正常的，不该算缺口。
    has_code = os.path.isdir(os.path.join(mod, 'src', 'main', 'java')) or \
        os.path.isdir(os.path.join(mod, 'src', 'test', 'java'))
    # 一个 IT 类都没有的模块，README 正文提到"集成测试"是正常的（讲道理、讲规范），
    # 不该被算成"写了集成测试却没写条数"。
    has_it = bool(glob.glob(os.path.join(mod, 'src', 'test', 'java', '**', '*IT.java'), recursive=True))
    silent = []
    if has_code and '单元测试' in text and not doc_unit:
        silent.append('单元')
    if has_code and has_it and '集成测试' in text and not doc_int:
        silent.append('集成')

    if len(doc_unit) > 1:
        problems.append(f'{mod}: README 里单元测试条数自相矛盾 {doc_unit}')
    if len(doc_int) > 1:
        problems.append(f'{mod}: README 里集成测试条数自相矛盾 {doc_int}')

    unit_actual, unit_files, unit_mtime, unit_orphans = count_tests(
        f'{mod}/target/surefire-reports/TEST-*.xml', mod, want_it=False)
    int_actual, int_files, int_mtime, int_orphans = count_tests(
        f'{mod}/target/failsafe-reports/TEST-*.xml', mod, want_it=True)
    if not int_files:
        # 本仓库的 IT 一律用 `-Dtest='*IT' verify` 跑，报告落在 surefire-reports 里，
        # failsafe 目录根本不生成。只看 failsafe 会把"集成 N 条"判成"未跑测试"。
        int_actual, int_files, int_mtime, int_orphans = count_tests(
            f'{mod}/target/surefire-reports/TEST-*.xml', mod, want_it=True)

    src_mtime = newest_source(mod)
    stale = []
    if unit_files and unit_mtime < src_mtime:
        stale.append('单测')
    if int_files and int_mtime < src_mtime:
        stale.append('集成')

    def judge(doc, actual, files, is_stale, label):
        if not doc:
            return ('-', 'README 未标注', False)
        if not files:
            return ('?', '未跑测试', False)
        if is_stale:
            return ('⏳', '报告过期未核对', False)
        d = doc[-1]
        if d == actual:
            return ('✓', '', False)
        return ('✗', f'README {d} vs 实际 {actual}', True)

    u_mark, u_note, u_bad = judge(doc_unit, unit_actual, unit_files, '单测' in stale, '单元')
    i_mark, i_note, i_bad = judge(doc_int, int_actual, int_files, '集成' in stale, '集成')

    if u_bad or i_bad:
        problems.append(f'{mod}: ' + '；'.join(x for x in (u_note, i_note) if x))

    # 有源码、README 写了条数，却一条报告都没有：在 --require-reports 下算失败。
    # 只查"单元"这一维——集成报告本来就只有部分模块有（不是每个模块都有 IT 类）。
    if require_reports and has_code and doc_unit and not unit_files:
        report_problems.append(
            f'{mod}: README 写了「{doc_unit[-1]} 条单元测试」，但拿不到任何 surefire 报告'
            f'（--require-reports：这一条数字实际上没被核对）')

    orphans = []
    if unit_orphans:
        orphans.append(f'单测 {unit_orphans} 个孤儿 XML')
    if int_orphans:
        orphans.append(f'集成 {int_orphans} 个孤儿 XML')
    rows.append((mod, u_mark, doc_unit[-1] if doc_unit else None, unit_actual if unit_files else None,
                 i_mark, doc_int[-1] if doc_int else None, int_actual if int_files else None,
                 ','.join(stale), '；'.join(orphans), ','.join(silent)))

if not rows:
    print('没有找到带 README 的模块。')
    sys.exit(0)

if '--tsv' in args:
    # 机器可读：模块\t单元文档\t单元实际\t集成文档\t集成实际\t单元状态\t集成状态\t静默(提到测试但没数字)
    for mod, u_mark, u_doc, u_act, i_mark, i_doc, i_act, _stale, _orphan, _silent in rows:
        print('\t'.join(str(x) if x is not None else '' for x in
                        (mod, u_doc, u_act, i_doc, i_act, u_mark, i_mark, _silent)))
    sys.exit(0)

width = max(len(r[0]) for r in rows) + 2
print(f"{'模块':<{width}} {'单元(文档/实际)':<20} {'集成(文档/实际)':<20} 备注")
print('-' * (width + 60))
for mod, u_mark, u_doc, u_act, i_mark, i_doc, i_act, stale, orphan, silent in rows:
    u = f'{u_mark} {u_doc if u_doc is not None else "-"}/{u_act if u_act is not None else "-"}'
    i = f'{i_mark} {i_doc if i_doc is not None else "-"}/{i_act if i_act is not None else "-"}'
    note = []
    if stale:
        note.append(f'报告可能过期({stale})')
    if orphan:
        note.append(f'⚠{orphan}，数字不可信')
    if silent:
        note.append(f'⚠{silent}提到测试但没写数字，无法校验')
    print(f'{mod:<{width}} {u:<20} {i:<20} {" ".join(note)}')

verified = sum(1 for r in rows if r[1] in ('✓', '✗') or r[4] in ('✓', '✗'))
skipped = sum(1 for r in rows if r[1] in ('-', '?', '⏳') and r[4] in ('-', '?', '⏳'))
silent_rows = [r[0] for r in rows if r[9]]
hc_want, hc_problems, hc_checked, hc_unseen = check_healthcheck_items()
all_problems = count_problems + review_dup + problems + hc_problems

# 全仓一个模块都没核对到 = 这份检查整体空转（CI 干净 checkout 就是这种状态），
# 不能输出"一致"了事。
if require_reports and verified == 0:
    report_problems.insert(
        0, f'全仓 {len(rows)} 个模块一个可用报告都没有，测试条数维度整段空转'
           f'（先跑测试再核对；CI 上这一步必须排在 verify 之后）')

print(f'\n共 {len(rows)} 个模块：{verified} 个数字已核对，{skipped} 个整模块跳过，问题 {len(all_problems)} 处。')
if silent_rows:
    print(f'另有 {len(silent_rows)} 个模块 README 提到测试但没写条数（无从校验，不是错，是缺口）：')
    print('  ' + '、'.join(silent_rows))
print(f'模块数口径：根 POM {actual_modules} 个 <module>，全仓 {actual_poms} 个 pom.xml（含根）；'
      f'文档里共 {len(count_rows)} 处出现模块/pom 数量')
if review_ids:
    latest = max(review_ids, key=lambda x: int(re.sub(r'[a-z]$', '', x.split('.')[-1])))
    scope = ' + '.join(f for f in review_files if os.path.isfile(f))
    print(f'条目编号：{scope} 共 {len(review_ids)} 条，最新 {latest}')
print(f'体检项数口径：healthcheck.sh 全仓分支实际 {hc_want} 项；'
      f'文档里 {hc_checked} 处口径已核对')
if hc_unseen:
    print(f'  ⚠ {len(hc_unseen)} 处没找到口径（措辞被改写？）：' + '、'.join(hc_unseen))

if report_problems:
    print(f'\n报告缺失（{len(report_problems)} 处，仅 --require-reports 下判失败）：')
    for p in report_problems:
        print(f'  - {p}')

if all_problems:
    print('\n不一致明细：')
    for p in all_problems:
        print(f'  - {p}')
    print('\n修法：改文档里的数字（测试条数以实际报告为准，模块数以根 POM 的 <module> 为准），'
          '或补跑测试后重新核对。')
    # 模块数是全仓常量、不依赖报告新旧，--strict 下即便是全仓扫描也判失败；
    # 测试条数在全仓扫描时只作线索（报告可能陈旧）。
    if strict and (count_problems or review_dup or hc_problems or not is_full_scan
                   or (require_reports and report_problems)):
        sys.exit(1)
    if is_full_scan:
        print('（全仓扫描时报告可能陈旧、或含已删除类的孤儿 XML，"实际值"只作线索；')
        print('  测试条数的判定请在单模块模式做：./scripts/healthcheck.sh <模块> —— 它会先清报告再跑测试）')
elif report_problems:
    # 没有"不一致"，但有模块根本没核对过——这不是一致，是没查。
    print('\n修法：跑完测试再核对（rm -rf <模块>/target/surefire-reports 后重跑该模块单测）。')
    if strict:
        sys.exit(1)
else:
    print('文档数字与实际测试条数一致。')

sys.exit(0)
PY