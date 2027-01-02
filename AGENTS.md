# AGENTS.md — 在这个仓库里干活之前先读这一页

这份文件是**给 AI 编码工具（和人）的入口**：只写"先去读什么、命令怎么敲、什么不许做、改完怎么算完"。
**不复制** `TESTING.md` / `ARCHITECTURE.md` / `MODULE_REVIEW.md` 的内容——那三份是正文，这里只是索引，
避免同一个事实存在两处、然后一起烂。

## 1. 三十秒建立上下文

| 想知道 | 读哪份 |
| --- | --- |
| 仓库是什么、版本、模块分几组、快速命令 | `PROJECT_CONTEXT.md`（新会话第一份） |
| 每个模块的端口、依赖关系、技术栈对照 | `ARCHITECTURE.md` |
| 测试怎么写、反模式、十一条硬规矩 | `TESTING.md` |
| 某个模块"当时是怎么测的、踩过什么坑"（冻结笔记，只读） | `docs/testing/MODULE-NOTES.md` |
| 某个模块**改过什么、为什么、实测多少** | `MODULE_REVIEW.md`（按 `4.6.N` 编号，只增不改；`4.6.312` 及以前在 `docs/history/MODULE_REVIEW-vol1-4.1-4.6.312.md`） |
| 全仓当前体检快照 | `HEALTHCHECK.md`（**生成物**，`./scripts/healthcheck-report.sh` 重写，别手改） |
| 某个配置项归哪个工具管、为什么改了不生效 | `docs/reference/`（目前有 `MAVEN-TEST-JVM-ARGS.md`：测试 JVM 参数与 JaCoCo 的关系） |

技术基线：Java **25**、Spring Boot **4.2.1**（Spring Framework 7）、Maven 3.9+、版本 `1.6.11-SNAPSHOT`、
75 个子模块、开发分支 `spring-boot-4.x`、发版线在 `main`。

## 2. 开工前自检

```bash
git status --short          # 工作区干净吗？有别人的改动吗？
git branch --show-current   # 在 spring-boot-4.x 上干活，不要在 main 上直接改
mvn -v                      # 需要 3.9+
docker info >/dev/null && echo docker-ok   # 要跑 IT 才需要
```

## 3. 改完必须过的四道闸

```bash
# 1) 单模块单测（最常用）
mvn -B -ntp -o -pl <模块> -Dtest='!*IT' -Dsurefire.failIfNoSpecifiedTests=false \
    -Dstructure.check.skip=true test

# 2) 覆盖率（改动了主代码就看一眼，别让基线掉）
mvn -B -ntp -o -pl <模块> -Dtest='!*IT' -Dstructure.check.skip=true -Pcoverage verify

# 3) 集成测试（动了装配 / SQL / 配置绑定 / 端口，必须跑）
export TESTCONTAINERS_HOST_OVERRIDE=127.0.0.1
./scripts/it-check.sh <模块>          # 全绿后自动清容器与孤儿卷

# 4) 断言强度（改了被测逻辑或断言就跑）
bash scripts/mutation-check.sh <模块> --show 5

# 全仓体检（L1 25 项，30 秒）
./scripts/healthcheck.sh --all
```

`./scripts/healthcheck.sh --all` 必须 **PASS 25 / FAIL 0**；`check-doc-numbers.sh` 必须 **问题 0 处**。

**体检结论要在干净检出里拿**：本地工作区常有未提交的修正，`./scripts/healthcheck.sh --all` 在这里绿
不代表提交内容绿。推之前用 `git worktree add /tmp/precheck <sha>` 开一份干净检出再跑一遍，
而且**不要**用 `| grep "PASS 17"` 之类收窄汇总行——失败时 grep 恰好无输出，看起来像"正常"。

**按改动范围选闸门，全量是例外**：只动一个模块就跑上面 1~4 那四条（2~12 分钟），
**不要**顺手跑全量。改了打包配置、`application.yml` 或新增可启动模块时，第 7 节末还欠一条启动冒烟。
`./scripts/release-check.sh`（约 2 小时，1.6.9 实测 125 分钟）只在四种情况跑：打 tag 发版、
改 CI workflow 或发版脚本本身、依赖大版本升级、距上次全绿已隔多轮改动且本次要对外交付。
判据与各档清单见 `TESTING.md` 第 6.5 节。

## 4. 红线（踩了就退回）

1. **不许用 H2 冒充真库**。`main` 连真实库，IT 用 Testcontainers 起真实 MySQL/PostgreSQL；`check-h2-residue.sh` 会拦。
2. **不许为了让构建变绿去改基线**。`coverage-baseline.txt`、`mutation-baseline.txt` 只能因为**真实提升**而上调；
   要降必须先在 `MODULE_REVIEW.md` 写明原因。
3. **不许 `@Disabled` / `assumeTrue` 藏失败**。IT 静默跳过由 `check-it-not-skipped.sh` 判失败；
   单测的 `skipped` 由 `check-skipped-tests.sh` 管，确有理由的跳过要登记在 `scripts/skipped-tests.txt` 并写清另一种环境怎么覆盖。
4. **IT 不许进 PIT**。PIT 只跑纯单测，两次 spike 都证明跑 IT 会假死。
5. **不许删别人的文件、不许改 `main` 历史**；`MODULE_REVIEW.md` 的旧条目只追加不修改。
6. **只清自己的容器**：`docker rm -fv` 只针对 `label=org.testcontainers=true`，匿名卷只清 `^[0-9a-f]{64}$`；
   `asura-mysql`、`yc-*`、`yichen-*` 这些是用户的，一个都不许碰。统一走 `./scripts/clean-testcontainers.sh`。

## 5. 提交与推送

- 提交信息：`<type>: <做了什么>`，type 用 `feat` / `fix` / `test` / `docs` / `chore` / `release` / `merge`。
- **多行中文提交信息写进文件再用 `git commit -F`**，不要把长中文塞进 `-m`（会被 shell 拆成 pathspec）。
- 推送前确认**上一轮 CI 已经出结论**：workflow 带 `concurrency: cancel-in-progress: true`，
  同一 ref 连推会取消前一个 run，看起来像"莫名红"。
- 一次只推进一个组件 / 一件事；改完把该动的地方一次改全（代码 + 测试 + README + 文档），不要留半截。

## 6. 文档同步义务（这条最容易漏）

- 动了测试条数 → 同步该模块 `README.md` 里的 `单元测试 N 条` / `集成测试 N 条`（两种语序都认，
  但**必须写数字**，`check-doc-numbers.sh` 会把"提了测试却没写条数"列成缺口）。
- 修了一个真问题 → 在 `MODULE_REVIEW.md` 末尾追加 `4.6.N+1`（编号连续、只增不改），写清"问题 → 原因与修法 → 实测数字 → 改动文件"。
- 定了新口径 → 写进 `TESTING.md` 对应章节，不要只写在提交信息里。
- `HEALTHCHECK.md` 是生成物：改完脚本后 `./scripts/healthcheck-report.sh` 重跑，不要手改。

## 7. 已知坑（都在 `TESTING.md` 有详细版，这里只列触发条件）

| 症状 | 真因 |
| --- | --- |
| `Could not find artifact ...:1.6.11-SNAPSHOT` | 本地 `~/.m2` 没装该 SNAPSHOT，先 `mvn -pl <模块> -am -DskipTests install` |
| `posix_fallocate ... error number 28` / `No space left on device` | Docker 虚拟盘被匿名卷塞满，跑 `./scripts/clean-testcontainers.sh` |
| 单测绿、IT 报 `No default constructor found` | 给类加了第二个构造器却没给 Spring 用的那个标 `@Autowired` |
| 本地红、CI 绿（或反过来）的计时/端口断言 | 断言赌了"时间已过去 1 秒"或"端口没被别人抢"，要改成注入时钟 / 换端口重试 |
| 报告里出现已删除测试类的 XML | `target/` 里的孤儿报告，判定前先 `rm -rf <模块>/target/surefire-reports` 再重跑 |
| `-Dserver.port` 没生效 | JVM 参数必须写在 `-jar` **之前**，写在后面会被当成程序参数 |

改了打包配置（`pom.xml` 的 boot 插件 / `classifier`）、`application.yml`，或新增一个可启动模块时，
再补一条：`./scripts/smoke-start.sh <模块>`（验"打出来的 jar 起得来"，见 `TESTING.md` 第 12 节）。
CI 的 `full` job 每次 push 也会跑全量冒烟，本地先跑是为了不等一小时才发现。
CI 的 `structure` job 每次 push 也会跑 `./scripts/healthcheck.sh --all`（不带 `--with-deps`），
所以"本地忘了跑体检"不再是漏网理由。

## 8. 交付一个改动的最小闭环

1. 设计：先说清改什么、边界在哪（大改动先写进 `MODULE_REVIEW.md` 或对应模块 README 的"关键实现说明"）。
2. 开发 + 测试：单测覆盖新增分支，装配类改动补 IT。
3. 验收：第 3 节四道闸 + `./scripts/healthcheck.sh --all` + `check-script-safety.sh`（改了 `scripts/` 时）。
4. 文档：第 6 节四项。
5. 提交推送 → 看 CI 四个 job（`structure`、`mutation` 3 分片、`full`、`deps` 仅定时）全绿，再合并 `main`。
   `full` 里含启动冒烟（41 个模块 `java -jar`），所以"包起不来"在合并前就会被拦。