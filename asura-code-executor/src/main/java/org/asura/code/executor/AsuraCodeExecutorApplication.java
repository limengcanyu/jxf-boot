package org.asura.code.executor;

import lombok.extern.slf4j.Slf4j;
import org.asura.code.executor.config.CodeExecutorProperties;
import org.asura.code.executor.util.SystemUtils;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.event.EventListener;


@Slf4j
@SpringBootApplication
@EnableConfigurationProperties(CodeExecutorProperties.class)
public class AsuraCodeExecutorApplication {

    public static void main(String[] args) {
        if (!SystemUtils.isJdkEnvironment()) {
            // 不用 System.exit(1)：退出码一样是 1，但那行在测试进程里执行就没人能跑到——
            // 这个分支是"整个模块的核心能力不成立"，正该是一条会被每次构建跑到的用例。
            // 抛出去由 JVM 以非零码退出，堆栈也把"死在哪一行"说清楚。
            throw new IllegalStateException("当前是 JRE 环境，没有 javac，无法编译代码；请换 JDK 25 运行");
        }
        SpringApplication.run(AsuraCodeExecutorApplication.class, args);
    }

    /**
     * 启动完成后把"当前处于什么状态"说清楚。
     *
     * <p>原来这里把 {@code http://localhost:8080} 写死在日志里——端口改了日志还说 8080。
     * 现在只打印开关状态和真实的执行边界，地址交给 {@code server.port}。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady(ApplicationReadyEvent event) {
        // @EventListener 方法只能有一个参数，就是事件本身；容器从事件里拿
        var context = event.getApplicationContext();
        CodeExecutorProperties properties = context.getBean(CodeExecutorProperties.class);
        String port = context.getEnvironment().getProperty("local.server.port",
                context.getEnvironment().getProperty("server.port", "?"));

        log.info("asura-code-executor 已启动，Web 端口 {}，进程 {}", port, SystemUtils.getProcessId());
        if (properties.enabled()) {
            log.warn("代码执行接口已开启（POST /api/java/execute/code | /upload），"
                    + "运行超时 {}、编译超时 {}，输出上限 {} 字符。这不是安全沙箱，不要在生产环境对外暴露。",
                    properties.timeout(), properties.compileTimeout(), properties.maxOutputBytes());
        } else {
            log.info("代码执行接口未开启（asura.code-executor.enabled=false），仅健康检查可用");
        }
        log.info("JVM 参数：{}", SystemUtils.getJvmArgs());
    }

}