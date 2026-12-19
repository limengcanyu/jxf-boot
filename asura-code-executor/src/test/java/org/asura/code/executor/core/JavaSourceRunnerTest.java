package org.asura.code.executor.core;

import org.asura.code.executor.config.CodeExecutorProperties;
import org.asura.code.executor.dto.ExecuteResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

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
        assertThat(result.elapsedMs()).isPositive();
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
}
