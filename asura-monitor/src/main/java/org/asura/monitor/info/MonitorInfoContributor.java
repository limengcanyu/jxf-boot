package org.asura.monitor.info;

import java.util.List;
import java.util.Map;

import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 往 {@code /actuator/info} 里塞内容。
 *
 * <p>默认 {@code /actuator/info} 是空的——很多人以为端点坏了。要自己实现
 * {@link InfoContributor}，或者开 {@code management.info.env.enabled} 让 {@code info.*} 属性生效。
 */
@Component
public class MonitorInfoContributor implements InfoContributor {

	private final Environment environment;

	public MonitorInfoContributor(Environment environment) {
		this.environment = environment;
	}

	@Override
	public void contribute(Info.Builder builder) {
		// activeProfiles 取的是运行时真值，不是"dev（全暴露）/ prod（只暴露需要的）"这种说明文字：
		// 排障时第一件事就是确认"这台机器到底跑的是哪个 profile"，写死的字符串一点用都没有
		builder.withDetail("module", Map.of(
				"name", "asura-monitor",
				"purpose", "actuator + prometheus 示例",
				"activeProfiles", List.of(environment.getActiveProfiles())));
	}

}
