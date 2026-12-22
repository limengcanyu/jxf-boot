package org.asura.code.executor.util;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.List;

import javax.tools.ToolProvider;

/**
 * 系统工具类
 */
public class SystemUtils {

    /**
     * 获取JVM进程ID
     */
    public static String getProcessId() {
        RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
        String name = runtimeBean.getName();
        return name.split("@")[0];
    }

    /**
     * 获取JVM启动参数
     */
    public static List<String> getJvmArgs() {
        RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
        return runtimeBean.getInputArguments();
    }

    /**
     * 检查是否为JDK环境。
     *
     * <p>判据是"能不能拿到编译器实现"，不是"能不能加载 {@code JavaCompiler} 接口"：
     * 后者是 JDK 模块里的普通接口，在裁剪过的运行时里也可能加载成功，但 {@code getSystemJavaCompiler()}
     * 会返回 null。直接问工具提供方，答案才和 {@link javax.tools.ToolProvider} 的实际行为一致。
     */
    public static boolean isJdkEnvironment() {
        return ToolProvider.getSystemJavaCompiler() != null;
    }

    /**
     * 获取系统信息
     */
    public static String getSystemInfo() {
        StringBuilder info = new StringBuilder();
        info.append("Java Version: ").append(System.getProperty("java.version")).append("\n");
        info.append("Java Home: ").append(System.getProperty("java.home")).append("\n");
        info.append("OS Name: ").append(System.getProperty("os.name")).append("\n");
        info.append("OS Arch: ").append(System.getProperty("os.arch")).append("\n");
        info.append("OS Version: ").append(System.getProperty("os.version")).append("\n");
        info.append("Process ID: ").append(getProcessId()).append("\n");
        info.append("Max Memory: ").append(Runtime.getRuntime().maxMemory() / 1024 / 1024).append("MB").append("\n");
        info.append("JDK Environment: ").append(isJdkEnvironment()).append("\n");
        return info.toString();
    }
}
