package org.asura.monitor.health;

import java.time.Duration;
import java.time.Instant;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * 自定义健康检查，出现在 {@code /actuator/health} 的 {@code demo} 组件下。
 *
 * <p>真实项目里这里应该是"依赖是否可用"的判断（数据库连接、下游接口、磁盘配额）。
 * 示例里给出一个永远 UP 的实现，重点是把写法摆出来：
 * 实现 {@link HealthIndicator}、加 {@code @Component}，组件名就是类名去掉 {@code HealthIndicator} 后缀。
 */
@Component
public class DemoHealthIndicator implements HealthIndicator {

	/** 进程启动时间。算 uptime 必须从这里起算——用 EPOCH 减出来的是 Unix 时间戳。 */
	private final Instant startedAt = Instant.now();

	@Override
	public Health health() {
		return Health.up()
			.withDetail("module", "asura-monitor")
			.withDetail("uptime", Duration.between(startedAt, Instant.now()).toSeconds() + "s")
			.build();
	}

}
