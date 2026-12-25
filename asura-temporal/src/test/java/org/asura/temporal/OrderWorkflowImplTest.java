package org.asura.temporal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link OrderWorkflowImpl} 里不依赖工作流运行时的纯函数。
 *
 * <p>{@code describe} 被 {@code private static} 改成包级可见就是为了能在这里直接测：
 * 它的两条分支（无 message、超长截断）只有"异常消息极长"或"message 为 null"才会走到，
 * 而真实活动失败时引擎生成的 message 永远是短的非空串，靠工作流测试永远覆盖不到。
 */
class OrderWorkflowImplTest {

    @Test
    void describeUsesExceptionMessage() {
        assertEquals("支付网关拒绝交易",
                OrderWorkflowImpl.describe(new RuntimeException("支付网关拒绝交易")));
    }

    @Test
    void describeFallsBackToClassNameWhenMessageIsNull() {
        assertEquals("IllegalStateException",
                OrderWorkflowImpl.describe(new IllegalStateException((String) null)));
    }

    @Test
    void describeTruncatesLongMessageToReasonColumnWidth() {
        String message = "验".repeat(300);

        String described = OrderWorkflowImpl.describe(new RuntimeException(message));

        // reason 列是 VARCHAR(255)，截到 200 留足余量，避免 Data too long 让"回写失败"变成主流程问题
        assertEquals(200, described.length());
        assertTrue(message.startsWith(described));
    }

    @Test
    void describeKeepsMessageOfExactlyReasonWidth() {
        String message = "验".repeat(200);

        // 恰好 200 必须原样保留：写成 >= 会白砍掉一个字，把「刚好放得下」的消息也截了
        assertEquals(message, OrderWorkflowImpl.describe(new RuntimeException(message)));
    }
}