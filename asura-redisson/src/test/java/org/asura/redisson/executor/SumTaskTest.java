package org.asura.redisson.executor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 求和任务。它会被序列化后丢给另一个实例执行，所以无参构造 + setter 必须能还原状态。
 */
class SumTaskTest {

    @Test
    @DisplayName("构造器版本直接算出区间和")
    void callWithConstructorArgs() throws Exception {
        assertThat(new SumTask(1, 100).call()).isEqualTo(5050L);
    }

    @Test
    @DisplayName("无参构造 + setter 还原后结果一致（模拟反序列化路径）")
    void callAfterSetters() throws Exception {
        SumTask task = new SumTask();
        task.setFrom(10);
        task.setTo(20);

        assertThat(task.getFrom()).isEqualTo(10);
        assertThat(task.getTo()).isEqualTo(20);
        assertThat(task.call()).isEqualTo(165L);
    }

    @Test
    @DisplayName("单元素区间就是它自己，from > to 时和为 0")
    void edgeRanges() throws Exception {
        assertThat(new SumTask(7, 7).call()).isEqualTo(7L);
        assertThat(new SumTask(5, 4).call()).isZero();
    }
}