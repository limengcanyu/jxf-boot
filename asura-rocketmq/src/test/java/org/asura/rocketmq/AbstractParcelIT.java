package org.asura.rocketmq;

import java.time.Duration;
import java.util.UUID;
import org.asura.rocketmq.domain.ParcelTrace;
import org.asura.rocketmq.domain.TraceStatus;
import org.asura.rocketmq.service.AlertInbox;
import org.asura.rocketmq.service.ParcelTracePublisher;
import org.asura.rocketmq.service.TraceProjection;
import org.asura.test.container.AbstractRocketMqIntegrationTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 运单轨迹集成测试基类。
 *
 * <p>所有 *IT 共用同一个 Spring 上下文和同一套容器，因此每个测试必须用自己的运单号，
 * 计数断言一律用「前后差值」：上一轮测试的消息可能还在路上，绝对值断言会随执行顺序飘。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractParcelIT extends AbstractRocketMqIntegrationTest {

    /** 单条消息从发送到可见的上限。容器在 CI 里可能更慢，给足余量。 */
    protected static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    protected ParcelTracePublisher publisher;

    @Autowired
    protected TraceProjection projection;

    @Autowired
    protected AlertInbox inbox;

    protected static String newWaybill() {
        return "IT-" + UUID.randomUUID().toString().substring(0, 8);
    }

    protected static ParcelTrace trace(String waybillNo, int sequence, TraceStatus status) {
        return new ParcelTrace(waybillNo, sequence, status, "南阳中转场", System.currentTimeMillis());
    }
}
