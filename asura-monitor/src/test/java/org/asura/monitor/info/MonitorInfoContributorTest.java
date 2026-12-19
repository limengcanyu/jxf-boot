package org.asura.monitor.info;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;

/**
 * 自定义 {@code InfoContributor}。
 *
 * <p>默认的 {@code /actuator/info} 是空的，很多人以为端点坏了。这里钉住"塞进去的东西是嵌套 Map"，
 * 因为写成字符串（{@code "asura-monitor, dev/prod"}）也能"有内容"，但监控系统读不到字段。
 */
class MonitorInfoContributorTest {

	private final MonitorInfoContributor contributor = new MonitorInfoContributor();

	@SuppressWarnings("unchecked")
	@Test
	@DisplayName("module 详情是嵌套结构，字段可被逐项读取")
	void contributesNestedModuleDetails() {
		Info.Builder builder = new Info.Builder();
		contributor.contribute(builder);

		Object module = builder.build().getDetails().get("module");

		assertThat(module).isInstanceOf(Map.class);
		Map<String, Object> details = (Map<String, Object>) module;
		assertThat(details).containsEntry("name", "asura-monitor");
		assertThat(details).containsEntry("purpose", "actuator + prometheus 示例");
		assertThat(String.valueOf(details.get("profiles"))).contains("dev").contains("prod");
	}

	@Test
	@DisplayName("重复 contribute 不会互相覆盖，两个 detail 键都留着")
	void contributesAlongsideOthers() {
		Info.Builder builder = new Info.Builder();
		builder.withDetail("app", "demo");
		contributor.contribute(builder);

		assertThat(builder.build().getDetails()).containsKeys("app", "module");
	}
}