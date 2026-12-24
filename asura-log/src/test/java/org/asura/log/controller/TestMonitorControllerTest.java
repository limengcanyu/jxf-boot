package org.asura.log.controller;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 这些端点本身是"给人看的样例"，但 {@code delay} 的上限校验是**真的**安全阀：
 * 没有上限，任何一个 curl 都能占满 Tomcat 线程池。
 */
class TestMonitorControllerTest {

	private final TestMonitorController controller = new TestMonitorController();

	@Test
	@DisplayName("基础 GET 返回成功")
	void basicGet() {
		assertThat(controller.basicGet()).containsEntry("status", "success");
	}

	@Test
	@DisplayName("带敏感参数的 GET 不回显手机号与密码")
	void withParamsDoesNotEchoSensitiveValues() {
		Map<String, Object> result = controller.getWithParams("test", 20, "13800138000", "123456");

		assertThat(result).containsEntry("status", "success");
		assertThat(result.get("receivedParams").toString())
			.isEqualTo("name=test, age=20")
			.doesNotContain("13800138000", "123456");
	}

	@Test
	@DisplayName("表单 POST 接收身份证字段（脱敏发生在日志层，不在接口层）")
	void formData() {
		assertThat(controller.formData("zhang", "110101199003078888"))
			.containsEntry("message", "表单数据接收成功");
	}

	@Test
	@DisplayName("JSON body 只回字段名，不回值")
	void jsonBody() {
		Map<String, Object> result = controller.jsonBody(Map.of("password", "123456"));

		assertThat(result).containsEntry("status", "success");
		assertThat(result.get("receivedFields").toString()).contains("password").doesNotContain("123456");
	}

	@Test
	@DisplayName("delay 在范围内正常返回，并带上实际延迟")
	void delayWithinRange() {
		assertThat(controller.delayOperation(0)).containsEntry("status", "success");
		assertThat(controller.delayOperation(1)).containsEntry("message", "延迟 1ms 后返回");
	}

	@Test
	@DisplayName("上界 5000 放行：边界写成 `>=` 会让最长的合法延迟直接 400")
	void acceptsDelayUpperBound() throws Exception {
		// 不能真睡 5 秒。先用中断把 sleep 打成立刻返回的 InterruptedException：
		// 拿到 503 说明校验放行了、走到了 sleep；拿到 400 就是边界写错。
		Thread.currentThread().interrupt();
		try {
			assertThatThrownBy(() -> controller.delayOperation(5000))
				.isInstanceOf(ResponseStatusException.class)
				.satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
					.as("5000 是合法上界，应当放行到 sleep 才被中断")
					.isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		}
		finally {
			Thread.interrupted();
		}
	}

	@Test
	@DisplayName("delayMs 越界（-1 / 5001）返回 400，不睡线程")
	void delayOutOfRange() {
		assertThatThrownBy(() -> controller.delayOperation(-1))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("delayMs 必须在 0 ~ 5000 之间");
		assertThatThrownBy(() -> controller.delayOperation(5001))
			.isInstanceOf(ResponseStatusException.class)
			.satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST));
	}

	@Test
	@DisplayName("线程被中断时转 503 并恢复中断标记，不吞掉 InterruptedException")
	void delayInterrupted() {
		Thread.currentThread().interrupt();
		try {
			assertThatThrownBy(() -> controller.delayOperation(10))
				.isInstanceOf(ResponseStatusException.class)
				.satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
					.isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
			assertThat(Thread.currentThread().isInterrupted()).as("中断标记要还回去").isTrue();
		}
		finally {
			Thread.interrupted();
		}
	}

	@Test
	@DisplayName("抛异常的端点按开关决定是否炸")
	void exceptionTest() {
		assertThat(controller.exceptionTest(false)).containsEntry("status", "success");
		assertThatThrownBy(() -> controller.exceptionTest(true))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("测试异常情况");
	}

}