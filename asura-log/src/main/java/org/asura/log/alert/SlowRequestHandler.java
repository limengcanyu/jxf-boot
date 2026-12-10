package org.asura.log.alert;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 慢请求处理器。
 *
 * <p>用 WARN 不用 ERROR：慢不等于错，打成 ERROR 会污染错误率、触发不该触发的告警规则。
 */
@Component
public class SlowRequestHandler {

	private static final Logger log = LoggerFactory.getLogger(SlowRequestHandler.class);

	@EventListener
	public void handleSlowRequest(SlowRequestEvent event) {
		log.warn("[慢请求] {} 耗时 {}ms 超过阈值 IP:{} 参数:{}",
				event.requestKey(),
				String.format("%.2f", event.durationMs()),
				event.clientIp(),
				event.params());

		// 需要接邮件 / 企业微信 / 告警平台时在这一层加，不要改拦截器。
	}

}
