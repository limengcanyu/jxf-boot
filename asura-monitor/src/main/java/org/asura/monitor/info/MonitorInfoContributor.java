package org.asura.monitor.info;

import java.util.Map;

import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

/**
 * 往 {@code /actuator/info} 里塞内容。
 *
 * <p>默认 {@code /actuator/info} 是空的——很多人以为端点坏了。要自己实现
 * {@link InfoContributor}，或者开 {@code management.info.env.enabled} 让 {@code info.*} 属性生效。
 */
@Component
public class MonitorInfoContributor implements InfoContributor {

	@Override
	public void contribute(Info.Builder builder) {
		builder.withDetail("module", Map.of(
				"name", "asura-monitor",
				"purpose", "actuator + prometheus 示例",
				"profiles", "dev（全暴露）/ prod（只暴露需要的）"));
	}

}
