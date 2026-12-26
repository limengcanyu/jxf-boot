package org.asura.code.executor.core;

import org.asura.code.executor.config.CodeExecutorProperties;
import org.asura.code.executor.dto.ExecuteResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 跑真子进程：这些断言依赖本机装了 JDK（有 javac）。
 * 环境里没有 javac 时 {@link JavaSourceRunner} 会在启动阶梯就失败，断言会直接暴露。
 */
@DisplayName("JavaSourceRunner：子进程编译执行")
class JavaSourceRunnerTest {

    /**
     * 编译预算给足 60 秒：这些用例要断言的几乎都是"运行阶段"的行为，
     * 让 javac 冷启动与运行超时各用各的预算，整仓并行构建时也不会把"编译慢"混进来。
     */
    private static JavaSourceRunner runner(Duration timeout, int maxOutput) {
        return runner(timeout, Duration.ofSeconds(60), maxOutput);
    }

    private static JavaSourceRunner runner(Duration timeout, Duration compileTimeout, int maxOutput) {
        return new JavaSourceRunner(new CodeExecutorProperties(true, timeout, compileTimeout, maxOutput, 65536));
    }

    @Test
    @DisplayName("正常代码能跑到 stdout")
    void runAndCaptureOutput() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("Hello", """
                public class Hello {
                    public static void main(String[] args) {
                        System.out.println("HELLO-FROM-EXECUTOR");
                        System.out.println("第二行 中文");
                    }
                }
                """);

        assertThat(result.success()).isTrue();
        assertThat(result.output()).contains("HELLO-FROM-EXECUTOR").contains("第二行 中文");
        assertThat(result.compileError()).isNull();
        // 只断"是正数"拦不住 `(nanoTime() - start) / 1_000_000` 的两个变异：
        // 减法换加法、除法换乘法都会得到一个正数（前者约 1e9，后者约 1e14），耗时却完全不对。
        // 编译 + 运行给到 60 秒预算，正常几秒内结束，这里给一个很宽但有意义的上界。
        // 下界取 1 而不是 0：这里至少起过两个子进程，"0 毫秒"只可能是 return 0 那种变异。
        assertThat(result.elapsedMs()).isBetween(1L, 60_000L);
    }

    @Test
    @DisplayName("跑完必须把临时目录删掉：`finally` 里的 deleteQuietly 被删会留下垃圾")
    void runRemovesTempWorkingDirectory() throws IOException {
        // 不能拿全局 java.io.tmpdir 做 before/after 计数：工作目录落在共用的 /tmp，
        // 而 PIT 会 fork 多个 minion 同时跑测试，别的 minion 建/删目录会让计数抖——
        // run 51781368252 的 1/3 片就是这么红的（"删除"那个变异在 runner 上假存活，
        // 得分 98.1% 而不是本地的 98.7%）。改成注入一个私有目录，断言只看得见自己的东西。
        Path privateTmp = Files.createTempDirectory("asura-code-private-");
        JavaSourceRunner runner = new JavaSourceRunner(
                new CodeExecutorProperties(true, Duration.ofSeconds(20), Duration.ofSeconds(60), 16384, 65536),
                prefix -> Files.createDirectories(privateTmp.resolve(prefix + System.nanoTime())));
        try {
            ExecuteResult result = runner.run("Hello", """
                    public class Hello {
                        public static void main(String[] args) {
                            System.out.println("cleanup");
                        }
                    }
                    """);

            assertThat(result.success()).isTrue();
            assertThat(countWorkDirs(privateTmp))
                    .as("跑完工作目录必须清零（asura-code-* 是每次执行现建的）")
                    .isZero();
        } finally {
            JavaSourceRunner.deleteQuietly(privateTmp);
        }
    }

    private static long countWorkDirs(Path tmp) throws IOException {
        try (var entries = Files.list(tmp)) {
            return entries.filter(p -> p.getFileName().toString().startsWith("asura-code-")).count();
        }
    }

    @Test
    @DisplayName("deleteQuietly 能删掉带子目录的整棵树：删除顺序必须由深到浅")
    void deleteQuietlyRemovesNestedTree() throws IOException {
        Path root = Files.createTempDirectory("asura-code-nested-");
        Path nested = Files.createDirectories(root.resolve("a/b"));
        Files.writeString(nested.resolve("C.class"), "x");

        // Files.walk 的顺序是父在前，不排序直接删会先撞上"目录非空"（异常被吞掉，目录留在原地）
        JavaSourceRunner.deleteQuietly(root);

        assertThat(Files.exists(root)).as("整棵临时目录树都应被删掉").isFalse();
    }

    @Test
    @DisplayName("输出上限是「最多保留 limit 个字符」：正好多一个字就要截断并打标")
    void readLimitedKeepsExactlyLimitCharacters() throws IOException {
        int limit = 10;
        InputStream in = new java.io.ByteArrayInputStream("0123456789X".getBytes(StandardCharsets.UTF_8));

        JavaSourceRunner.Captured captured = runner(Duration.ofSeconds(5), 16384).readLimited(in, limit);

        // `kept.length() < limit` 改成 `<= limit` 会多留一个字，而"输出远超上限"的用例
        // （几千字）两种写法都截断、只差一个字符，看不出区别；这里卡死 limit 与 limit+1 的边界
        assertThat(captured.text())
                .startsWith("0123456789")
                .contains("已截断")
                .doesNotContain("X");
        assertThat(captured.text()).startsWith("0123456789\n...");
    }

    @Test
    @DisplayName("编译失败只回编译错误，不泄露服务器临时目录")
    void compileFailureHasNoTempPath() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("Typ", """
                public class Typ {
                    public static void main(String[] args) {
                        int x = "abc";
                    }
                }
                """);

        assertThat(result.success()).isFalse();
        assertThat(result.compileError()).isNotNull();
        assertThat(result.compileError()).contains("Typ.java");
        assertThat(result.compileError()).doesNotContain("asura-code-");
        assertThat(result.output()).isNull();
    }

    @Test
    @DisplayName("带 package 的源码按全限定名启动")
    void runPackagedClass() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("Packed", """
                package org.asura.demo;

                public class Packed {
                    public static void main(String[] args) {
                        System.out.println("PACKED-OK");
                    }
                }
                """);

        assertThat(result.success()).isTrue();
        assertThat(result.output()).contains("PACKED-OK");
    }

    @Test
    @DisplayName("输出超上限被截断并给出提示")
    void truncateLongOutput() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 200).run("Big", """
                public class Big {
                    public static void main(String[] args) {
                        for (int i = 0; i < 200; i++) {
                            System.out.println("LINE-" + i);
                        }
                    }
                }
                """);

        assertThat(result.success()).isTrue();
        assertThat(result.output()).contains("已截断").hasSizeLessThan(400);
    }

    @Test
    @DisplayName("死循环被超时强杀，主进程不受影响")
    void killOnTimeout() {
        long start = System.nanoTime();
        ExecuteResult result = runner(Duration.ofSeconds(2), 16384).run("Loop", """
                public class Loop {
                    public static void main(String[] args) {
                        while (true) { }
                    }
                }
                """);
        long costMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(result.success()).isFalse();
        assertThat(result.output()).contains("执行超时");
        // 2 秒运行超时 + 最多 2 秒补读 + 编译时间，留足余量但不能无限等
        assertThat(costMs).isLessThan(15_000);
        // 这只测试本身还能继续跑，说明被杀的是子进程而不是 JVM
        assertThat(Thread.currentThread().isAlive()).isTrue();
    }

    @Test
    @DisplayName("超时诊断：没有尾巴就只报超时，不拼空标题")
    void diagnosticsWithoutTail() {
        assertThat(JavaSourceRunner.withDiagnostics("执行超时", null)).isEqualTo("执行超时");
        assertThat(JavaSourceRunner.withDiagnostics("执行超时", "  ")).isEqualTo("执行超时");
    }

    @Test
    @DisplayName("超时诊断：真尾巴套标题，capture 自己合成的文案不套")
    void diagnosticsWithTail() {
        assertThat(JavaSourceRunner.withDiagnostics("执行超时", "tick0\n"))
                .isEqualTo("执行超时\n--- 超时前已产生的输出 ---\ntick0\n");
        // capture 拿不到尾巴时返回的是它自己写的话，不是子进程输出
        assertThat(JavaSourceRunner.withDiagnostics("执行超时", "读取输出失败：TimeoutException"))
                .isEqualTo("执行超时\n读取输出失败：TimeoutException")
                .doesNotContain("已产生的输出");
        assertThat(JavaSourceRunner.withDiagnostics("执行超时", "执行被中断"))
                .isEqualTo("执行超时\n执行被中断")
                .doesNotContain("已产生的输出");
    }

    @Test
    @DisplayName("超时被杀时，死之前打印的内容要跟着回来")
    void timeoutKeepsPartialOutput() {
        ExecuteResult result = runner(Duration.ofSeconds(3), 16384).run("Chatty", """
                public class Chatty {
                    public static void main(String[] args) {
                        System.out.println("tick0");
                        System.out.flush();
                        while (true) { }
                    }
                }
                """);

        // 原来两个超时分支都把 capture() 补读回来的尾巴扔了，只剩一句"执行超时"，
        // 调用方无法判断卡在哪一步——而那几行 tick 正是唯一的线索。
        assertThat(result.success()).isFalse();
        assertThat(result.output())
                .contains("执行超时")
                .contains("--- 超时前已产生的输出 ---")
                .contains("tick0");
    }

    @Test
    @DisplayName("args 真的传给了 main，不是只写在签名上")
    void passesArgsToMain() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("Args", """
                public class Args {
                    public static void main(String[] args) {
                        System.out.println("count=" + args.length + " first=" + (args.length > 0 ? args[0] : "-"));
                    }
                }
                """, "alpha", "beta");

        assertThat(result.success()).isTrue();
        assertThat(result.output()).contains("count=2 first=alpha");
    }

    @Test
    @DisplayName("args 为 null 时按没有参数处理，不抛 NPE")
    void nullArgsMeansNoArguments() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("Plain", """
                public class Plain {
                    public static void main(String[] args) {
                        System.out.println("count=" + args.length);
                    }
                }
                """, (String[]) null);

        assertThat(result.success()).isTrue();
        assertThat(result.output()).contains("count=0");
    }

    @Test
    @DisplayName("运行超时很短时报的是执行超时，且用的是运行预算而不是编译预算")
    void runTimeoutUsesRunBudgetNotCompileBudget() {
        // 编译给 60 秒、运行只给 1 秒，线程睡 3 秒必然被运行超时杀掉。
        // 整改前编译与运行共用一个 timeout，机器满载时 javac 冷启动就超过 1 秒，
        // 返回的是"编译超时"，而调用方以为自己在测"执行超时"。
        //
        // 这里刻意不断言"被杀之前打印的内容还在"：1 秒预算下 JVM 冷启动可能还没跑到第一条
        // println，残留输出有没有取决于机器负载。超时分支会尽力带回 partial（见 capture()），
        // 但那属于"尽力而为"，不该进断言。
        ExecuteResult result = runner(Duration.ofSeconds(1), Duration.ofSeconds(60), 16384).run("Sleepy", """
                public class Sleepy {
                    public static void main(String[] args) throws Exception {
                        Thread.sleep(3000);
                    }
                }
                """);

        assertThat(result.success()).isFalse();
        assertThat(result.output()).contains("执行超时（1 秒）").doesNotContain("编译超时");
    }

    @Test
    @DisplayName("编译预算独立后，运行超时再短也不会掐断编译")
    void compileBudgetIsIndependent() {
        // 运行 1 秒、编译 60 秒，程序本身瞬间结束：只要编译没被误杀就一定成功。
        // 这条在整仓并行构建时才有区分度——正是原来 killOnTimeout 偶发失败的那个场景。
        ExecuteResult result = runner(Duration.ofSeconds(1), Duration.ofSeconds(60), 16384).run("Quick", """
                public class Quick {
                    public static void main(String[] args) {
                        System.out.println("QUICK-OK");
                    }
                }
                """);

        assertThat(result.success()).isTrue();
        assertThat(result.output()).contains("QUICK-OK");
    }

    @Test
    @DisplayName("编译预算被调到极小值时，死在编译阶段而不是执行阶段")
    void tinyCompileBudgetFailsAtCompileStage() {
        // 编译只给 1 毫秒，javac 无论如何来不及；运行给 20 秒。
        // 如果编译阶段误用运行预算，这里会正常编译并打印 COMPILED，这条断言就有区分度。
        ExecuteResult result = runner(Duration.ofSeconds(20), Duration.ofMillis(1), 16384).run("Comp", """
                public class Comp {
                    public static void main(String[] args) {
                        System.out.println("COMPILED");
                    }
                }
                """);

        assertThat(result.success()).isFalse();
        assertThat(result.output()).contains("编译超时").contains("1 毫秒").doesNotContain("COMPILED");
        // 编译超时不等于编译报错：调用方不该看到一个"语法错误"的假消息
        assertThat(result.compileError()).isNull();
    }

    @Test
    @DisplayName("非零退出码算执行失败，输出照样带回")
    void nonZeroExitIsFailure() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("Boom", """
                public class Boom {
                    public static void main(String[] args) {
                        System.out.println("before");
                        throw new IllegalStateException("boom");
                    }
                }
                """);

        assertThat(result.success()).isFalse();
        assertThat(result.output()).contains("before").contains("IllegalStateException");
    }

    @Test
    @DisplayName("类名里带路径分隔符时，写源文件就失败，报「执行器启动失败」而不是抛异常")
    void invalidClassNameFailsAsStartupError() {
        ExecuteResult result = runner(Duration.ofSeconds(20), 16384).run("bad/Name", "public class A { }");

        assertThat(result.success()).isFalse();
        assertThat(result.output()).startsWith("执行器启动失败");
        assertThat(result.compileError()).isNull();
    }

    // ===== 以下是"子进程出意外"那一层：真跑子进程复现不了（要等满 2 秒、要让输出流读到一半抛异常），
    // 用桩 Process / 桩 InputStream 直接喂 capture 与 readLimited。它们对应的是"线上真出意外时
    // 不能把整个请求打成 500"的兜底，所以每条都要有断言。

    @Test
    @DisplayName("读输出的线程被中断：回「执行被中断」，并把中断标记还回去")
    void interruptedWhileWaiting() {
        Thread.interrupted();

        JavaSourceRunner.Captured captured = runner(Duration.ofSeconds(1), 16384)
                .capture(new StubProcess(InputStream.nullInputStream(), WaitMode.INTERRUPTED), 1024, Duration.ofSeconds(1));

        assertThat(captured.timedOut()).isTrue();
        assertThat(captured.text()).isEqualTo("执行被中断");
        assertThat(Thread.currentThread().isInterrupted()).as("中断标记必须还回去，否则后续 IO 会莫名失败").isTrue();
        Thread.interrupted();
    }

    @Test
    @DisplayName("进程已退出但输出迟迟读不完：按读取失败降级，文案里不能出现 null")
    void stalledReaderIsReportedNotThrown() {
        JavaSourceRunner.Captured captured = runner(Duration.ofSeconds(1), 16384)
                .capture(new StubProcess(new SlowStream(5000), WaitMode.FINISHED), 1024, Duration.ofSeconds(30));

        assertThat(captured.timedOut()).isTrue();
        // TimeoutException 的 getMessage() 是 null，直接拼进去会变成"读取输出失败：null"
        assertThat(captured.text()).startsWith("读取输出失败").doesNotContain("null");
    }

    @Test
    @DisplayName("超时强杀后输出流仍不 EOF：拿不到尾巴就不拿，只报超时")
    void timeoutWithoutPartialOutput() {
        JavaSourceRunner.Captured captured = runner(Duration.ofSeconds(1), 16384)
                .capture(new StubProcess(new SlowStream(3000), WaitMode.TIMEOUT), 1024, Duration.ofMillis(200));

        assertThat(captured.timedOut()).isTrue();
        assertThat(captured.text()).isEmpty();
    }

    @Test
    @DisplayName("输出流读到一半 IOException：保留已经读到的部分，不当失败")
    void readFailureKeepsPartialOutput() {
        JavaSourceRunner.Captured captured = new JavaSourceRunner(
                new CodeExecutorProperties(true, Duration.ofSeconds(1), Duration.ofSeconds(1), 16384, 65536))
                .readLimited(new FailingStream("前半段", new IOException("流被关了")), 1024);

        assertThat(captured.timedOut()).isFalse();
        assertThat(captured.text()).isEqualTo("前半段");
    }

    @Test
    @DisplayName("java.home 下没有可执行 javac 时退化成裸命令名，交给 PATH")
    void toolPathFallsBackToBareName() {
        String original = System.getProperty("java.home");
        try {
            System.setProperty("java.home", "/definitely/not/a/jdk");
            assertThat(JavaSourceRunner.toolPath("javac")).isEqualTo("javac");
        } finally {
            System.setProperty("java.home", original);
        }
    }

    @Test
    @DisplayName("临时目录为 null 或已不存在时，清理不抛异常")
    void deleteQuietlyToleratesMissing() {
        JavaSourceRunner.deleteQuietly(null);
        JavaSourceRunner.deleteQuietly(Path.of("/definitely/not/exists/asura-code-x"));
    }

    @Test
    @DisplayName("抹路径时入参有 null 就原样返回，不做字符串替换")
    void scrubToleratesNull() {
        assertThat(JavaSourceRunner.scrub(null, Path.of("/tmp/x"))).isNull();
        assertThat(JavaSourceRunner.scrub("hello", null)).isEqualTo("hello");
    }

    /** 只实现 capture 会碰到的几个方法：输出流、waitFor、destroy 都是可编排的。 */
    private enum WaitMode { FINISHED, TIMEOUT, INTERRUPTED }

    private static final class StubProcess extends Process {

        private final InputStream in;
        private final WaitMode mode;

        private StubProcess(InputStream in, WaitMode mode) {
            this.in = in;
            this.mode = mode;
        }

        @Override
        public InputStream getInputStream() {
            return in;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            if (mode == WaitMode.INTERRUPTED) {
                throw new InterruptedException("测试打断");
            }
            return mode == WaitMode.FINISHED;
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public java.io.OutputStream getOutputStream() {
            return java.io.OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public void destroy() {
            // 桩进程没有真实句柄，destroyForcibly 走默认实现后落到这里
        }
    }

    /** 一直不 EOF、也不返回数据：模拟"子进程被杀但管道没关"。 */
    private static final class SlowStream extends InputStream {

        private final long millis;

        private SlowStream(long millis) {
            this.millis = millis;
        }

        @Override
        public int read() throws IOException {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return -1;
        }
    }

    /** 先吐一段内容，再抛 IOException。 */
    private static final class FailingStream extends InputStream {

        private final byte[] head;
        private final IOException failure;
        private int pos;

        private FailingStream(String head, IOException failure) {
            this.head = head.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            this.failure = failure;
        }

        @Override
        public int read() throws IOException {
            if (pos < head.length) {
                return head[pos++] & 0xFF;
            }
            throw failure;
        }
    }
}
