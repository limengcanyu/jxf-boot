package org.asura.logstash.health;

import java.util.function.Supplier;

import ch.qos.logback.classic.LoggerContext;
import net.logstash.logback.appender.LogstashTcpSocketAppender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Logstash 通道的健康检查。
 *
 * <p>整改前 {@code /actuator/health} 恒为 {@code UP}：Logstash 端口根本不通、所有日志都丢了，
 * 健康检查照样是绿的。健康检查的作用恰恰是"现在能不能用"，日志管道断了属于不健康——
 * 排查线上问题时最怕的就是"日志里什么都没有，但一切都显示正常"。
 *
 * <p>三个状态要分开：
 * <ul>
 *   <li>root 上没挂 {@code LOGSTASH} appender：dev profile 的设计就是这样（只打控制台），
 *       不算不健康，但要写清 {@code enabled=false}，免得误以为在发；</li>
 *   <li>appender 挂了但没连上：{@code DOWN}，detail 给出目标地址与重连间隔；</li>
 *   <li>连上：{@code UP}，detail 给出当前连接的地址。</li>
 * </ul>
 */
@Component
public class LogstashHealthIndicator implements HealthIndicator {

    /** logstash.xml 里的 appender 名，健康检查按名字取。 */
    public static final String APPENDER_NAME = "LOGSTASH";

    private final Supplier<LoggerContext> contextSupplier;

    public LogstashHealthIndicator() {
        this(() -> (LoggerContext) LoggerFactory.getILoggerFactory());
    }

    /** 测试用：换一个只装了本用例 appender 的 context。 */
    LogstashHealthIndicator(Supplier<LoggerContext> contextSupplier) {
        this.contextSupplier = contextSupplier;
    }

    @Override
    public Health health() {
        LoggerContext context = contextSupplier.get();
        if (context == null) {
            return Health.unknown().withDetail("reason", "没有 logback LoggerContext，日志系统未初始化").build();
        }

        var appender = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).getAppender(APPENDER_NAME);
        if (appender == null) {
            return Health.up()
                    .withDetail("enabled", false)
                    .withDetail("reason", "当前 profile 只打控制台，没有配置 LOGSTASH appender")
                    .build();
        }
        if (!(appender instanceof LogstashTcpSocketAppender tcp)) {
            return Health.down()
                    .withDetail("enabled", true)
                    .withDetail("reason", "LOGSTASH appender 类型是 " + appender.getClass().getName()
                            + "，不是 LogstashTcpSocketAppender")
                    .build();
        }
        if (!tcp.isStarted()) {
            return Health.down()
                    .withDetail("enabled", true)
                    .withDetail("reason", "appender 未启动")
                    .build();
        }

        return tcp.getConnectedDestination()
                .map(destination -> Health.up()
                        .withDetail("enabled", true)
                        .withDetail("destination", destination.toString())
                        .build())
                .orElseGet(() -> Health.down()
                        .withDetail("enabled", true)
                        .withDetail("destinations", tcp.getDestinations().toString())
                        .withDetail("reconnectionDelay", String.valueOf(tcp.getReconnectionDelay()))
                        .withDetail("reason", "没有连上任何 Logstash 节点，日志正在丢弃")
                        .build());
    }
}