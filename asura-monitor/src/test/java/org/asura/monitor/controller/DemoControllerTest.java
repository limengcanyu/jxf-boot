package org.asura.monitor.controller;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.asura.monitor.dto.CompanyInfoDTO;
import org.asura.monitor.dto.UserInfoDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 业务接口与它产生的指标。
 *
 * <p>这个模块的价值全在"调用之后指标真的动了"，所以断言不看返回值就够——返回值是死数据，
 * 指标才是指标。用 {@link SimpleMeterRegistry} 而不是 mock：mock 只能验"increment 被调过"，
 * 验不了 tag 拼错（{@code type=company} 写成 {@code type=Company} 后 Prometheus 查询全部落空）。
 */
class DemoControllerTest {

	private SimpleMeterRegistry registry;
	private DemoController controller;

	@BeforeEach
	void setUp() {
		registry = new SimpleMeterRegistry();
		controller = new DemoController(registry);
	}

	@Test
	@DisplayName("公司查询返回 id 与公司信息，并给 type=company 计数 +1")
	void companyQuery() {
		CompanyInfoDTO result = controller.company(7L);

		assertThat(result).isEqualTo(new CompanyInfoDTO(7L, "C00001", "公司C00001"));
		assertThat(registry.get("asura.monitor.query").tag("type", "company").counter().count()).isEqualTo(1.0);
		assertThat(registry.get("asura.monitor.query").tag("type", "user").counter().count()).isZero();
	}

	@Test
	@DisplayName("用户查询返回用户名且不含密码字段，计数落在 type=user 上")
	void userQuery() {
		UserInfoDTO result = controller.user(9L);

		assertThat(result).isEqualTo(new UserInfoDTO(9L, "rock"));
		assertThat(registry.get("asura.monitor.query").tag("type", "user").counter().count()).isEqualTo(1.0);
		assertThat(registry.get("asura.monitor.query").tag("type", "company").counter().count()).isZero();
	}

	@Test
	@DisplayName("计时器对两个接口都计时，调用两次记两次")
	void timerRecordsEveryCall() {
		controller.company(1L);
		controller.user(1L);

		assertThat(registry.get("asura.monitor.query.duration").timer().count()).isEqualTo(2L);
		assertThat(registry.get("asura.monitor.query.duration").timer().totalTime(java.util.concurrent.TimeUnit.NANOSECONDS))
				.isGreaterThanOrEqualTo(0.0);
	}

	@Test
	@DisplayName("计数是按 tag 分开的累加，不共用同一个 meter")
	void countersAreTaggedSeparately() {
		controller.company(1L);
		controller.company(2L);
		controller.user(3L);

		assertThat(registry.get("asura.monitor.query").tag("type", "company").counter().count()).isEqualTo(2.0);
		assertThat(registry.get("asura.monitor.query").tag("type", "user").counter().count()).isEqualTo(1.0);
		assertThat(registry.getMeters()).hasSize(3);
	}
}