package org.asura.arthas.service;

import java.util.List;
import java.util.concurrent.locks.LockSupport;

import org.asura.arthas.config.DemoProperties;
import org.asura.arthas.domain.Money;
import org.asura.arthas.domain.OrderLine;
import org.asura.arthas.domain.Quote;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 订单定价。方法拆成两层（{@link #quote} 循环累加、{@link #discountPercent} 纯函数），
 * 是为了让 {@code trace} / {@code stack} 能看见"慢在哪一层、谁调了折扣规则"——
 * 全塞进一个方法里，诊断工具也只能看到一整块耗时。
 */
@Service
public class PricingService {

    private static final Logger log = LoggerFactory.getLogger(PricingService.class);

    private static final int DISCOUNT_TIER_1_ITEMS = 3;

    private static final int DISCOUNT_TIER_1_PERCENT = 10;

    private static final int DISCOUNT_TIER_2_ITEMS = 5;

    private static final int DISCOUNT_TIER_2_PERCENT = 15;

    private final DemoProperties demoProperties;

    public PricingService(DemoProperties demoProperties) {
        this.demoProperties = demoProperties;
    }

    public Quote quote(List<OrderLine> lines) {
        if (lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("至少需要一行订单");
        }

        Money subtotal = Money.ZERO;
        int itemCount = 0;
        for (OrderLine line : lines) {
            simulateLatency();
            subtotal = subtotal.plus(line.amount());
            itemCount += line.quantity();
        }

        int discountPercent = discountPercent(itemCount);
        Money total = subtotal.percentOff(discountPercent);
        log.debug("报价：{} 件，小计 {}，折扣 {}%，应付 {}", itemCount, subtotal.toYuan(),
                discountPercent, total.toYuan());
        return new Quote(subtotal, discountPercent, total, itemCount);
    }

    /** 折扣规则单独成方法：纯函数、无状态，改规则时不用碰循环。 */
    public int discountPercent(int itemCount) {
        if (itemCount >= DISCOUNT_TIER_2_ITEMS) {
            return DISCOUNT_TIER_2_PERCENT;
        }
        if (itemCount >= DISCOUNT_TIER_1_ITEMS) {
            return DISCOUNT_TIER_1_PERCENT;
        }
        return 0;
    }

    /**
     * 给诊断演示用的可控延迟。默认 0 时这段不产生任何等待；
     * 用 {@link LockSupport#parkNanos} 而不是 {@code Thread.sleep}，不抛受检异常，调用方不用处理 InterruptedException。
     */
    private void simulateLatency() {
        long latencyMillis = demoProperties.latencyMillis();
        if (latencyMillis > 0) {
            LockSupport.parkNanos(latencyMillis * 1_000_000L);
        }
    }
}
