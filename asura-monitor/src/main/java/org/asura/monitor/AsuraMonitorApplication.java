package org.asura.monitor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 可观测性示例：Actuator 端点暴露策略 + 自定义健康检查 + 自定义指标。
 *
 * <p>原来这个模块里有两个 {@code @SpringBootApplication}（{@code org.asura.actuator} 与
 * {@code org.asura.prometheus}），而 {@code spring-boot-maven-plugin} 的 {@code mainClass}
 * 只指向前者。后者既不是入口、也没有任何被扫描到的组件，是纯死代码。
 */
@SpringBootApplication
public class AsuraMonitorApplication {

	public static void main(String[] args) {
		SpringApplication.run(AsuraMonitorApplication.class, args);
	}

}
