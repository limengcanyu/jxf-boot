package org.asura.rocketmq.domain;

/**
 * 告警收件箱里的一条记录。
 *
 * @param bornAtEpochMilli     broker 收到消息的时间，延迟消息可以据此算出真实延迟
 * @param consumedAtEpochMilli 消费到的时间
 */
public record ReceivedAlert(
        AlertKind kind,
        String waybillNo,
        String message,
        String msgId,
        long bornAtEpochMilli,
        long consumedAtEpochMilli) {

    /** 从 broker 收到到被消费的间隔，用来验证延迟消息真的延迟了。 */
    public long deliveryDelayMillis() {
        return consumedAtEpochMilli - bornAtEpochMilli;
    }
}
