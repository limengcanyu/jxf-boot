package org.asura.monitor.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

/**
 * 自定义健康检查。
 *
 * <p>这个类没有任何依赖，纯函数式，所以能在单测阶段验完——不需要起容器。
 * 重点钉两件事：状态必须是 UP（写错成 {@code Health.unknown()} 生产上会被当成 DOWN 处理），
 * uptime 必须是从进程启动算的秒数（原来的写法拿 EPOCH 去减，出来的是 Unix 时间戳）。
 */
class DemoHealthIndicatorTest {

	private final DemoHealthIndicator indicator = new DemoHealthIndicator();

	@Test
	@DisplayName("状态是 UP，组件名与模块名写进详情")
	void reportsUpWithModuleDetail() {
		Health health = indicator.health();

		assertThat(health.getStatus()).isEqualTo(Status.UP);
		assertThat(health.getDetails()).containsEntry("module", "asura-monitor");
	}

	@Test
	@DisplayName("uptime 是「秒数 + s」的小数字，不是 Unix 时间戳")
	void uptimeIsSecondsNotEpoch() {
		String uptime = String.valueOf(indicator.health().getDetails().get("uptime"));

		assertThat(uptime).matches("\\d+s");
		long seconds = Long.parseLong(uptime.substring(0, uptime.length() - 1));
		// 刚 new 出来的实例 uptime 只能是 0 或个位数，绝不可能是 1e9 级别的时间戳
		assertThat(seconds).isBetween(0L, 60L);
	}

	@Test
	@DisplayName("多次调用都返回 UP，uptime 单调不减")
	void uptimeIsMonotonic() throws Exception {
		long first = seconds(indicator.health());
		Thread.sleep(1100L);
		long second = seconds(indicator.health());

		assertThat(second).isGreaterThanOrEqualTo(first).isGreaterThanOrEqualTo(1L);
		assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
	}

	private static long seconds(Health health) {
		String uptime = String.valueOf(health.getDetails().get("uptime"));
		return Long.parseLong(uptime.substring(0, uptime.length() - 1));
	}
}