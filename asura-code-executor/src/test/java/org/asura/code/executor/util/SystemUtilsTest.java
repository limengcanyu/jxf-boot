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

        assertThat(args).isNotNull().doesNotContainNull();
    }

    @Test
    @DisplayName("当前跑在 JDK 上（有 javax.tools.JavaCompiler），否则代码执行器根本没法工作")
    void jdkEnvironmentIsDetected() {
        assertThat(SystemUtils.isJdkEnvironment()).isTrue();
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
    @DisplayName("工具类可以被实例化（隐式构造器，JaCoCo 会把类声明行算在它上面）")
    void instantiable() {
        assertThat(new SystemUtils()).isNotNull();
    }
}