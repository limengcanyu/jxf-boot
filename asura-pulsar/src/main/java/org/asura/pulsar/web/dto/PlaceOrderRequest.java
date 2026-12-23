package org.asura.pulsar.web.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import org.asura.pulsar.domain.OrderEventType;

/**
 * 发布一个订单事件。
 *
 * @param orderId  订单号，同时作为消息 key
 * @param sequence 同一订单内的事件序号，从 1 开始
 * @param type     事件类型
 * @param amount   金额，{@code SHIPPED} 可以不给
 *
 * <p>金额与事件类型是否匹配在这里就拦住：{@code CREATED} / {@code PAID} / {@code CANCELLED}
 * 在消费端必须带正数金额，不带的话这条事件<b>注定</b>被拒绝、重试两次后进死信。
 * 生产者侧放行只会让调用方拿着 202 以为没事，等到对账时才发现订单停在 NEW。</p>
 *
 * <p>消费端的校验不因此删掉：topic 里的消息可能来自别的系统，边界校验只是把"自己造的错误请求"
 * 提前打回去，不能替代消费端的权威判断（纵深防御）。</p>
 */
public record PlaceOrderRequest(
        @NotBlank String orderId,
        @Min(1) int sequence,
        @NotNull OrderEventType type,
        BigDecimal amount) {

    /**
     * 事件类型要求金额时，金额必须为正数。{@code type} 为空时交给 {@code @NotNull} 报错，
     * 不在这里重复。
     */
    @AssertTrue(message = "amount 必须为正数：CREATED / PAID / CANCELLED 都带金额，只有 SHIPPED 可以省略")
    public boolean isAmountConsistentWithType() {
        return type == null || !type.amountRequired() || (amount != null && amount.signum() > 0);
    }
}