package org.asura.admin.client.controller;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import org.asura.admin.client.controller.DemoController.Greeting;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 被监控端的业务接口。
 *
 * <p>这个接口唯一的"业务价值"就是让控制台里有指标可看，所以除了返回值，
 * 还要钉住计数器的全名 {@code asura.admin.client.hello}——Prometheus 会把点换成下划线、
 * 补齐 {@code _total}，名字写错的话 SBA 的 Metrics 页里是空的，而接口照样 200。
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
	@DisplayName("调用返回 name 与固定文案，时间戳由服务端生成")
	void returnsGreeting() {
		Greeting greeting = controller.hello("rock");

		assertThat(greeting.name()).isEqualTo("rock");
		assertThat(greeting.message()).isEqualTo("hello from asura-admin client");
		assertThat(greeting.at()).isNotNull();
	}

	@Test
	@DisplayName("每次调用计数 +1，计数器名字与描述按约定注册")
	void countsEveryCall() {
		controller.hello("a");
		controller.hello("b");

		assertThat(registry.get("asura.admin.client.hello").counter().count()).isEqualTo(2.0);
		assertThat(registry.get("asura.admin.client.hello").counter().getId().getDescription())
				.isEqualTo("被监控端 hello 接口的调用次数");
	}

	@Test
	@DisplayName("Greeting 是 record：字段同名访问器 + 值相等语义")
	void greetingIsValueType() {
		OffsetDateTime at = OffsetDateTime.parse("2026-01-02T03:04:05Z");

		assertThat(new Greeting("x", "m", at)).isEqualTo(new Greeting("x", "m", at));
		assertThat(new Greeting("x", "m", at)).isNotEqualTo(new Greeting("y", "m", at));
	}
}