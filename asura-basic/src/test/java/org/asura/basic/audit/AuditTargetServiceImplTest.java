package org.asura.basic.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 被审计服务的自身行为，重点是被中断时的收尾。
 *
 * <p>整改前 catch 里只有 {@code e.printStackTrace()}：中断标志被吞、堆栈进 stdout，
 * 线程池里的线程会"看起来正常"地继续跑。现在必须恢复中断标志并换成受检的失败语义。</p>
 */
class AuditTargetServiceImplTest {

    private final AuditTargetServiceImpl service = new AuditTargetServiceImpl();

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @Test
    @DisplayName("新增与更新立刻返回 success")
    void addAndUpdate() {
        assertThat(service.addRecord()).isEqualTo("success");
        assertThat(service.updateRecord()).isEqualTo("success");
    }

    @Test
    @DisplayName("慢调用正常结束：睡够 1200 毫秒后返回慢文案")
    void slowReturns() {
        assertThat(service.slowRecord()).isEqualTo("slow but success");
    }

    @Test
    @DisplayName("被中断：抛 IllegalStateException 包装原因，且中断标志被恢复")
    void slowInterrupted() {
        Thread.currentThread().interrupt();

        assertThatThrownBy(service::slowRecord)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("中断")
                .hasCauseInstanceOf(InterruptedException.class);

        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }
}