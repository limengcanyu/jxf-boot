package org.asura.rocketmq.web.dto;

import org.asura.rocketmq.domain.PublishReceipt;

/**
 * 发送回执。
 *
 * @param queueId 消息落到的队列，同一运单应始终相同
 * @param tag     实际使用的标签（TRACE / ALERT / REMINDER）
 */
public record PublishResultResponse(String msgId, int queueId, long queueOffset, String tag) {

    public static PublishResultResponse of(PublishReceipt receipt, String tag) {
        return new PublishResultResponse(receipt.msgId(), receipt.queueId(), receipt.queueOffset(), tag);
    }
}
