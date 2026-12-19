package org.asura.log.interceptor;

import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.asura.log.alert.SlowRequestEvent;
import org.asura.log.metrics.RequestMetrics;
import org.asura.log.util.SensitiveDataUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 请求监控拦截器：耗时统计 + 指标 + 慢请求告警 + 脱敏日志。
 *
 * <p>两个关键点：
 * <ul>
 * <li>开始时间放在 {@code request} 的 attribute 里，不用 {@code ThreadLocal}。
 * 异步请求（{@code Callable}/{@code DeferredResult}）第二次 dispatch 换了线程，
 * ThreadLocal 读不到，原来会导致"耗时算不出来、活跃请求数还减了一次"。</li>
 * <li>状态码取 {@code ex != null && status < 400 ? 500 : status}。
 * 原来直接读 {@code response.getStatus()}，实测异常请求真实返回 500、日志却写 200——
 * 这种"日志说成功、用户拿到 500"的错位比没有日志更坏。</li>
 * </ul>
 */
public class RequestMonitorInterceptor implements HandlerInterceptor {

	private static final Logger log = LoggerFactory.getLogger(RequestMonitorInterceptor.class);

	/** 请求开始时间（纳秒）存在这个 attribute 上。 */
	private static final String START_ATTR = RequestMonitorInterceptor.class.getName() + ".startNanos";

	private final long slowThresholdMs;

	private final boolean trustForwardedHeaders;

	private final RequestMetrics requestMetrics;

	private final ApplicationEventPublisher eventPublisher;

	public RequestMonitorInterceptor(long slowThresholdMs, boolean trustForwardedHeaders,
			RequestMetrics requestMetrics, ApplicationEventPublisher eventPublisher) {
		this.slowThresholdMs = slowThresholdMs;
		this.trustForwardedHeaders = trustForwardedHeaders;
		this.requestMetrics = requestMetrics;
		this.eventPublisher = eventPublisher;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		// 异步请求会二次进入 preHandle，attribute 还在就说明是同一次请求，不要重复计数
		if (request.getAttribute(START_ATTR) == null) {
			request.setAttribute(START_ATTR, System.nanoTime());
			requestMetrics.incrementActiveRequests();
		}
		return true;
	}

	@Override
	public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
			Object handler, Exception ex) {
		Object startNanos = request.getAttribute(START_ATTR);
		if (startNanos == null) {
			// 没有开始时间说明不是本拦截器记录的（比如 forward/include 的子请求），不参与统计
			return;
		}
		request.removeAttribute(START_ATTR);

		try {
			long costNanos = System.nanoTime() - (Long) startNanos;
			double costMs = costNanos / (double) TimeUnit.MILLISECONDS.toNanos(1);

			String requestKey = request.getMethod() + ":" + request.getRequestURI();
			String clientIp = SensitiveDataUtils.getClientIp(request, trustForwardedHeaders);
			String params = SensitiveDataUtils.desensitizeParams(collectParams(request));
			int status = resolveStatus(response, ex);

			requestMetrics.recordRequest(requestKey, costNanos, status >= 500);
			logRequest(requestKey, status, costMs, clientIp, params, ex);

			if (costMs > slowThresholdMs) {
				eventPublisher.publishEvent(new SlowRequestEvent(requestKey, costMs, clientIp, params));
			}
		}
		finally {
			requestMetrics.decrementActiveRequests();
		}
	}

	/**
	 * 异常还在往上抛时 {@code response.getStatus()} 可能仍是 200（错误状态由后续的
	 * 错误页面机制设置），所以按异常兜底成 500。
	 */
	private static int resolveStatus(HttpServletResponse response, Exception ex) {
		int status = response.getStatus();
		if (ex != null && status < 400) {
			return HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
		}
		return status;
	}

	private static Map<String, String> collectParams(HttpServletRequest request) {
		Map<String, String> params = new HashMap<>();
		Enumeration<String> names = request.getParameterNames();
		while (names.hasMoreElements()) {
			String name = names.nextElement();
			params.put(name, request.getParameter(name));
		}
		// 请求体参数（JSON）需要在 filter 里缓存 body 才能读，这里只处理 query/form 参数。
		return params;
	}

	private void logRequest(String requestKey, int status, double costMs, String clientIp, String params,
			Exception ex) {
		String formattedCost = String.format("%.2f", costMs);
		if (ex != null) {
			log.warn("请求详情 [{}] 状态:{} IP:{} 耗时:{}ms 参数:{} 异常:{}",
					requestKey, status, clientIp, formattedCost, params, ex.toString(), ex);
		}
		else {
			log.info("请求详情 [{}] 状态:{} IP:{} 耗时:{}ms 参数:{}",
					requestKey, status, clientIp, formattedCost, params);
		}
	}

}
