package org.asura.pulsar.web.dto;

/**
 * 运行计数，用于确认"两个订阅各自消费了多少、被幂等挡掉了多少"。
 *
 * @param published       成功写入 broker 的事件数
 * @param billingAccepted 通过幂等检查并参与折叠的事件数
 * @param billingDropped  记账侧因重复/迟到被丢弃的事件数
 * @param auditAccepted   进入审计流的事件数
 * @param auditDropped    审计侧因重复被丢弃的事件数
 */
public record StatsResponse(
        int published,
        int billingAccepted,
        int billingDropped,
        int auditAccepted,
        int auditDropped) {
}