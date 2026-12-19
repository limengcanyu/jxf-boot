package org.asura.mybatis.plus.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 操作人上下文。
 * <p>
 * 重点不是 set/get，而是"线程之间互不串味"：ThreadLocal 没清理时，线程池复用的线程
 * 会把上一个请求的操作人带给下一个请求，审计日志就会记错人。
 */
class OperatorContextTest {

    @AfterEach
    void tearDown() {
        OperatorContext.clear();
    }

    @Test
    void startsEmptyOnAFreshThread() {
        assertThat(OperatorContext.current()).isNull();
    }

    @Test
    void setAndClearWork() {
        OperatorContext.set(new Operator("u-1", "张三"));

        assertThat(OperatorContext.current()).isEqualTo(new Operator("u-1", "张三"));

        OperatorContext.clear();

        assertThat(OperatorContext.current()).isNull();
    }

    @Test
    void valueIsNotSharedWithOtherThreads() throws Exception {
        OperatorContext.set(new Operator("u-1", "张三"));
        String[] seen = new String[1];

        Thread other = new Thread(() -> {
            seen[0] = String.valueOf(OperatorContext.current());
            OperatorContext.set(new Operator("u-2", "李四"));
        });
        other.start();
        other.join();

        assertThat(seen[0]).isEqualTo("null");
        assertThat(OperatorContext.current()).isEqualTo(new Operator("u-1", "张三"));
    }
}