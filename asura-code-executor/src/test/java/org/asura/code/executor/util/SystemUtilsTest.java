package org.asura.code.executor.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 启动日志要用的那几项系统信息。
 *
 * <p>{@code isJdkEnvironment()} 是启动类的第一道门：JRE 环境下没有 {@code javac}，
 * 整个模块的核心能力直接不成立，所以要真去探 {@code javax.tools.JavaCompiler} 这个类。
 */
@DisplayName("SystemUtils：系统信息")
class SystemUtilsTest {

    @Test
    @DisplayName("进程 ID 与 RuntimeMXBean 的 name 前缀一致")
    void processIdComesFromRuntimeBean() {
        String expected = ManagementFactory.getRuntimeMXBean().getName().split("@")[0];

        assertThat(SystemUtils.getProcessId()).isEqualTo(expected).containsOnlyDigits();
    }

    @Test
    @DisplayName("JVM 参数是可读列表，不是 null")
    void jvmArgsAreAvailable() {
        List<String> args = SystemUtils.getJvmArgs();

        // 只断"不是 null、没空元素"是拦不住 `return Collections.emptyList()` 的：
        // 这个方法的全部价值就是把 -Xmx/-Dxxx 这些真实参数透出去，所以要跟 RuntimeMXBean 对一遍
        assertThat(args)
                .isEqualTo(ManagementFactory.getRuntimeMXBean().getInputArguments())
                .doesNotContainNull();
    }

    @Test
    @DisplayName("当前跑在 JDK 上（有 javax.tools.JavaCompiler），否则代码执行器根本没法工作")
    void jdkEnvironmentIsDetected() {
        assertThat(SystemUtils.isJdkEnvironment()).isTrue();
    }

    @Test
    @DisplayName("拿不到编译器实现时判为 JRE：不是看能不能加载 JavaCompiler 接口")
    void missingCompilerMeansJre() {
        try (org.mockito.MockedStatic<javax.tools.ToolProvider> toolProvider =
                     org.mockito.Mockito.mockStatic(javax.tools.ToolProvider.class)) {
            // 裁剪过的运行时里 JavaCompiler 接口能加载、getSystemJavaCompiler() 却返回 null，
            // 这条分支就是为那种环境留的
            toolProvider.when(javax.tools.ToolProvider::getSystemJavaCompiler).thenReturn(null);

            assertThat(SystemUtils.isJdkEnvironment()).isFalse();
        }
    }

    @Test
    @DisplayName("系统信息包含启动日志依赖的每一项")
    void systemInfoHasAllFields() {
        String info = SystemUtils.getSystemInfo();

        assertThat(info)
                .contains("Java Version: ")
                .contains("Java Home: ")
                .contains("OS Name: ")
                .contains("OS Arch: ")
                .contains("Max Memory: ")
                .contains("Process ID: ")
                .contains("JDK Environment: true");
        assertThat(info).endsWith("\n");
    }

    @Test
    @DisplayName("Max Memory 是 MB 数：两次除以 1024 变成乘，必须能被查出来")
    void systemInfoReportsMaxMemoryInMegabytes() {
        // `maxMemory() / 1024 / 1024` 里任何一个除法被换成乘法，量级就从几百 MB 变成几 TB 级，
        // 但 "Max Memory: " 这个前缀照样在，上面那条 contains 抓不到
        long expectedMb = Runtime.getRuntime().maxMemory() / 1024 / 1024;

        assertThat(SystemUtils.getSystemInfo()).contains("Max Memory: " + expectedMb + "MB");
    }

    @Test
    @DisplayName("工具类可以被实例化（隐式构造器，JaCoCo 会把类声明行算在它上面）")
    void instantiable() {
        assertThat(new SystemUtils()).isNotNull();
    }
}