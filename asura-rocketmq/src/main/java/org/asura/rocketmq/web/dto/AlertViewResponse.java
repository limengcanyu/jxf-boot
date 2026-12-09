package org.asura.rocketmq.web.dto;

import org.asura.rocketmq.domain.ReceivedAlert;

/**
 * 告警收件箱条目。
 *
 * @param deliveryDelayMillis 从 broker 收到到被消费的间隔，延迟消息可以看到真实的延迟量
 */
public record AlertViewResponse(String kind, String waybillNo, String message, String msgId, long deliveryDelayMillis) {

    public static AlertViewResponse of(ReceivedAlert alert) {
        return new AlertViewResponse(alert.kind().name(), alert.waybillNo(), alert.message(),
                alert.msgId(), alert.deliveryDelayMillis());
    }
}
