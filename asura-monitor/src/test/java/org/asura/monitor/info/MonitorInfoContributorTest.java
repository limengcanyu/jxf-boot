package org.asura.monitor.info;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;
import org.springframework.mock.env.MockEnvironment;

/**
 * 自定义 {@code InfoContributor}。
 *
 * <p>默认的 {@code /actuator/info} 是空的，很多人以为端点坏了。这里钉住"塞进去的东西是嵌套 Map"，
 * 因为写成字符串（{@code "asura-monitor, dev/prod"}）也能"有内容"，但监控系统读不到字段。
 */
class MonitorInfoContributorTest {

	private final MockEnvironment environment = new MockEnvironment();

	private final MonitorInfoContributor contributor = new MonitorInfoContributor(environment);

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
		// 整改前这里是写死的说明文字"dev（全暴露）/ prod（只暴露需要的）"，
		// 排障时想看的是"这台机器实际跑哪个 profile"，写死的字符串答不了
		assertThat(details).containsEntry("activeProfiles", java.util.List.of());
	}

	@Test
	@DisplayName("激活的 profile 来自 Environment，是运行时真值")
	void reflectsActiveProfiles() {
		environment.setActiveProfiles("prod");

		Info.Builder builder = new Info.Builder();
		contributor.contribute(builder);

		@SuppressWarnings("unchecked")
		Map<String, Object> details = (Map<String, Object>) builder.build().getDetails().get("module");
		assertThat(details).containsEntry("activeProfiles", java.util.List.of("prod"));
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