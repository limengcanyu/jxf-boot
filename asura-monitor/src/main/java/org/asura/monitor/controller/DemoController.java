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

	private final Timer queryTimer;

	public DemoController(MeterRegistry registry) {
		this.companyQueries = Counter.builder("asura.monitor.query")
			.tag("type", "company")
			.description("公司信息查询次数")
			.register(registry);
		this.userQueries = Counter.builder("asura.monitor.query")
			.tag("type", "user")
			.description("用户信息查询次数")
			.register(registry);
		this.queryTimer = Timer.builder("asura.monitor.query.duration")
			.description("查询耗时")
			.register(registry);
	}

	@GetMapping("/company/{id}")
	public CompanyInfoDTO company(@PathVariable long id) {
		return queryTimer.record(() -> {
			companyQueries.increment();
			return new CompanyInfoDTO(id, "C00001", "公司C00001");
		});
	}

	@GetMapping("/user/{id}")
	public UserInfoDTO user(@PathVariable long id) {
		return queryTimer.record(() -> {
			userQueries.increment();
			return new UserInfoDTO(id, "rock");
		});
	}

}
