package org.asura.monitor.controller;

import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.asura.monitor.dto.CompanyInfoDTO;
import org.asura.monitor.dto.UserInfoDTO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 两个业务接口，用来产生点可观测的东西：调用计数、耗时、健康检查。
 *
 * <p>原来的 {@code UserInfoDTO} 带 {@code password} 字段、接口直接返回 {@code 123456}——
 * 一个讲"怎么把系统暴露出去"的模块，反过来教人把密码暴露出去。
 */
@RestController
@RequestMapping("/api")
public class DemoController {

	private final Counter companyQueries;

	private final Counter userQueries;

	private final Timer companyTimer;

	private final Timer userTimer;

	public DemoController(MeterRegistry registry) {
		this.companyQueries = Counter.builder("asura.monitor.query")
			.tag("type", "company")
			.description("公司信息查询次数")
			.register(registry);
		this.userQueries = Counter.builder("asura.monitor.query")
			.tag("type", "user")
			.description("用户信息查询次数")
			.register(registry);
		// 两条耗时指标都带 type，且发布直方图：
		// 不带 type 时 company 与 user 混在一个 timer 里，P99 是两者叠加，慢的是哪个接口查不出来；
		// 不发布直方图时 Prometheus 只有 _count/_sum，算出来的是平均值，长尾永远看不见。
		this.companyTimer = Timer.builder("asura.monitor.query.duration")
			.tag("type", "company")
			.description("公司信息查询耗时")
			.publishPercentileHistogram()
			.register(registry);
		this.userTimer = Timer.builder("asura.monitor.query.duration")
			.tag("type", "user")
			.description("用户信息查询耗时")
			.publishPercentileHistogram()
			.register(registry);
	}

	@GetMapping("/company/{id}")
	public CompanyInfoDTO company(@PathVariable long id) {
		return companyTimer.record(() -> {
			companyQueries.increment();
			return new CompanyInfoDTO(id, "C00001", "公司C00001");
		});
	}

	@GetMapping("/user/{id}")
	public UserInfoDTO user(@PathVariable long id) {
		return userTimer.record(() -> {
			userQueries.increment();
			return new UserInfoDTO(id, "rock");
		});
	}

}
