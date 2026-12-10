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

    private static JavaSourceRunner runner(Duration timeout, int maxOutput) {
        return new JavaSourceRunner(new CodeExecutorProperties(true, timeout, maxOutput, 65536));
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
        // 2 秒超时 + 最多 2 秒补读 + 编译时间，留足余量但不能无限等
        assertThat(costMs).isLessThan(15_000);
        // 这只测试本身还能继续跑，说明被杀的是子进程而不是 JVM
        assertThat(Thread.currentThread().isAlive()).isTrue();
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
}