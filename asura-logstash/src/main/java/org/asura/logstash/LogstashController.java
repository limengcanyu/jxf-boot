package org.asura.logstash;

import java.util.Locale;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 打一条日志，用来验证"日志能不能到 Logstash"。
 *
 * <p>原来这里只有一句 {@code log.debug(...)}，而 root level 是 INFO，
 * 于是接口返回 200、日志里什么都没有——这个模块唯一的功能从来没跑通过。
 *
 * <p>现在默认打 INFO，并把 traceId 放进 MDC：Logstash 那边能按 traceId 字段搜到整条链路。
 */
@RestController
public class LogstashController {

	private static final Logger log = LoggerFactory.getLogger(LogstashController.class);

	/** 一次最多打多少条，防止被当成压测入口。 */
	private static final int MAX_COUNT = 1000;

	/**
	 * 打 {@code count} 条指定级别的日志，返回本次的 traceId。
	 *
	 * @param level 日志级别：trace / debug / info / warn / error，大小写不敏感
	 * @param count 条数，1 ~ 1000
	 */
	@GetMapping("/printLog")
	public LogRecord printLog(@RequestParam(defaultValue = "info") String level,
			@RequestParam(defaultValue = "1") int count) {

		Level target = Level.parse(level);
		if (count < 1 || count > MAX_COUNT) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"count 必须在 1 ~ " + MAX_COUNT + " 之间，收到 " + count);
		}

		String traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
		int written = 0;
		try (MDC.MDCCloseable ignored = MDC.putCloseable("traceId", traceId)) {
			for (int i = 1; i <= count; i++) {
				if (write(target, i, count)) {
					written++;
				}
			}
		}
		return new LogRecord(target.name(), count, written, traceId);
	}

	/**
	 * @return 这条日志是否真的被写出去。级别被 root 或包级 level 过滤掉时返回 {@code false}——
	 * 接口要如实报告，否则 {@code count=5} 看起来打了 5 条，实际容器里一条都没有。
	 */
	private boolean write(Level level, int index, int total) {
		if (!level.enabled(log)) {
			return false;
		}
		level.log(log, "第 {} / {} 条日志", index, total);
		return true;
	}

	/**
	 * 本次请求的结果。
	 *
	 * @param level   实际使用的级别（大写）
	 * @param count   请求打多少条
	 * @param written 实际写出去多少条。{@code written < count} 说明这个级别被运行时 level 过滤了，
	 *                不是接口出错——但必须让调用方看见，否则 {@code level=trace} 会一直"成功"地什么都不打
	 * @param traceId 写进 MDC 的 trackId，也是接口返回值——拿去 Logstash 里搜这个值
	 */
	public record LogRecord(String level, int count, int written, String traceId) {
	}

	/**
	 * 只接受 slf4j 的五个级别，避免拼错时静默什么都不打。
	 *
	 * <p>每个常量直接带上"怎么打"，而不是在调用处写 switch：switch 覆盖全部常量之后，
	 * javac 仍会生成一个不可达的 default 分支，覆盖率永远差一格，也容易在加新级别时漏改。
	 */
	enum Level {

		TRACE(Logger::trace, Logger::isTraceEnabled),
		DEBUG(Logger::debug, Logger::isDebugEnabled),
		INFO(Logger::info, Logger::isInfoEnabled),
		WARN(Logger::warn, Logger::isWarnEnabled),
		ERROR(Logger::error, Logger::isErrorEnabled);

		private final LogAction action;

		private final LevelCheck check;

		Level(LogAction action, LevelCheck check) {
			this.action = action;
			this.check = check;
		}

		boolean enabled(Logger logger) {
			return check.enabled(logger);
		}

		void log(Logger logger, String message, Object first, Object second) {
			action.log(logger, message, first, second);
		}

		static Level parse(String raw) {
			try {
				return valueOf(raw.trim().toUpperCase(Locale.ROOT));
			}
			catch (IllegalArgumentException e) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
						"不支持的日志级别：" + raw + "，可用 trace/debug/info/warn/error");
			}
		}

		/** slf4j 的 {@code (String, Object, Object)} 重载，五个级别签名一致。 */
		@FunctionalInterface
		interface LogAction {

			void log(Logger logger, String message, Object first, Object second);

		}

		/** 对应的 {@code isXxxEnabled()}，用来判断这条日志会不会真被打出来。 */
		@FunctionalInterface
		interface LevelCheck {

			boolean enabled(Logger logger);

		}
	}

}