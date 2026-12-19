package org.asura.log.controller;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 各种形态的测试接口，用来验证耗时统计、参数脱敏、慢请求告警、异常统计。
 *
 * <p>指标在 {@code /actuator/prometheus}。
 */
@RestController
@RequestMapping("/api/test")
public class TestMonitorController {

	/** 模拟耗时上限，不设上限等于开了个"占满 Tomcat 线程池"的开关。 */
	private static final int MAX_DELAY_MS = 5000;

	/** GET，用来验证基本统计。 */
	@GetMapping("/basic")
	public Map<String, String> basicGet() {
		return Map.of("status", "success", "message", "基础 GET 接口");
	}

	/** 带敏感参数的 GET，用来验证脱敏。 */
	@GetMapping("/with-params")
	public Map<String, Object> getWithParams(@RequestParam String name, @RequestParam Integer age,
			@RequestParam(required = false) String mobile, @RequestParam(required = false) String password) {
		// 敏感参数不回显，只看日志
		return Map.of("status", "success", "receivedParams", "name=" + name + ", age=" + age);
	}

	/** 表单 POST，用来验证身份证脱敏。 */
	@PostMapping("/form-data")
	public Map<String, String> formData(@RequestParam String username, @RequestParam String idcard) {
		return Map.of("status", "success", "message", "表单数据接收成功");
	}

	/** JSON body，用来验证 body 里的参数不会被当成 query 参数记进日志。 */
	@PostMapping("/json-body")
	public Map<String, Object> jsonBody(@RequestBody Map<String, Object> body) {
		return Map.of("status", "success", "receivedFields", body.keySet());
	}

	/**
	 * 可控耗时接口，用来验证慢请求告警。
	 *
	 * @param delayMs 0 ~ 5000
	 */
	@GetMapping("/delay")
	public Map<String, String> delayOperation(@RequestParam(defaultValue = "100") int delayMs) {
		if (delayMs < 0 || delayMs > MAX_DELAY_MS) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"delayMs 必须在 0 ~ " + MAX_DELAY_MS + " 之间，收到 " + delayMs);
		}
		try {
			TimeUnit.MILLISECONDS.sleep(delayMs);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "被中断", e);
		}
		return Map.of("status", "success", "message", "延迟 " + delayMs + "ms 后返回");
	}

	/** 抛异常的接口，用来验证异常统计与"日志状态码跟真实响应一致"。 */
	@GetMapping("/with-exception")
	public Map<String, String> exceptionTest(@RequestParam(defaultValue = "false") boolean throwException) {
		if (throwException) {
			throw new IllegalStateException("测试异常情况的请求统计");
		}
		return Map.of("status", "success");
	}

}
