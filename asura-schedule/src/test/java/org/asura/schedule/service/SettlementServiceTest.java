package org.asura.schedule.service;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 结算逻辑的纯单元测试：不启 Spring、不碰 Quartz。
 * <p>
 * 批处理最容易出错的不是"正常能不能算对"，而是"一条坏数据会不会拖死整批"、
 * "失败会不会无限重试"。这两件事在这里钉住。
 */
class SettlementServiceTest {

    private InMemorySettlementRepository repository;
    private SettlementService service;

    @BeforeEach
    void setUp() {
        repository = new InMemorySettlementRepository();
        // per-record-millis 设 0：单测不该等真实时间
        service = new SettlementService(repository, new ScheduleProperties(
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, false)));
    }

    @Test
    @DisplayName("一轮批处理把能结算的都结算掉，坏数据单独失败、不影响同批其它记录")
    void badRecordDoesNotBreakWholeBatch() {
        SettlementService.BatchResult result = service.processBatch(10);

        assertThat(result.picked()).isEqualTo(6);
        assertThat(result.succeeded()).isEqualTo(4);
        assertThat(result.failed()).isEqualTo(2);
        assertThat(repository.find("S-1").orElseThrow().status()).isEqualTo(SettlementStatus.DONE);
        assertThat(repository.find("S-6").orElseThrow().status()).isEqualTo(SettlementStatus.DONE);
        assertThat(repository.find("S-4").orElseThrow().status()).isEqualTo(SettlementStatus.FAILED);
    }

    @Test
    @DisplayName("失败计数逐轮累加，达到上限转 DEAD 且不再被捞起")
    void failedRecordBecomesDeadAfterMaxRetry() {
        service.processBatch(10);
        service.processBatch(10);
        SettlementRecord afterTwo = repository.find("S-4").orElseThrow();
        assertThat(afterTwo.attempts()).isEqualTo(2);
        assertThat(afterTwo.status()).isEqualTo(SettlementStatus.FAILED);
        assertThat(afterTwo.lastError()).contains("对账不平");

        service.processBatch(10);
        SettlementRecord dead = repository.find("S-4").orElseThrow();
        assertThat(dead.attempts()).isEqualTo(3);
        assertThat(dead.status()).isEqualTo(SettlementStatus.DEAD);

        // 已 DEAD 的不会再被捞起来，另一笔也已在同一轮达上限，队列清空
        assertThat(service.processBatch(10).picked()).isZero();
    }

    @Test
    @DisplayName("batch-size 限制单轮条数，积压留到下一轮")
    void batchSizeCapsOneRound() {
        service = new SettlementService(repository, new ScheduleProperties(
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 2, 3, Duration.ZERO, false)));

        assertThat(service.processBatch().picked()).isEqualTo(2);
        assertThat(repository.countByStatuses(java.util.Set.of(SettlementStatus.PENDING))).isEqualTo(4);
    }

    @Test
    @DisplayName("全部结算完后返回空批次，任务不会空转报错")
    void emptyBatchWhenNothingToDo() {
        service.processBatch(10);
        service.processBatch(10);
        service.processBatch(10);
        service.processBatch(10);

        SettlementService.BatchResult result = service.processBatch();
        assertThat(result.empty()).isTrue();
        assertThat(result.succeeded()).isZero();
        assertThat(repository.countByStatuses(java.util.Set.of(SettlementStatus.DONE))).isEqualTo(4);
    }

    @Test
    @DisplayName("线程被中断：转成 IllegalStateException 且保留中断标志，不吞掉")
    void interruptedRunKeepsInterruptFlag() {
        SettlementService slow = new SettlementService(repository, new ScheduleProperties(
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ofSeconds(30), false)));
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(slow::processBatch)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("被中断");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("重置：结算过的记录恢复成种子 PENDING")
    void resetRestoresSeedData() {
        service.processBatch(10);
        service.reset();

        assertThat(repository.countByStatuses(java.util.Set.of(SettlementStatus.PENDING))).isEqualTo(6);
    }

    @Test
    @DisplayName("统计值不能为负，picked=0 即空批次")
    void batchResultValidation() {
        assertThatThrownBy(() -> new SettlementService.BatchResult(-1, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为负");
        // 三个参数各自都要拦：漏一个就会出现"成功 3 条、失败 -1 条"这种统计
        assertThatThrownBy(() -> new SettlementService.BatchResult(0, -1, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为负");
        assertThatThrownBy(() -> new SettlementService.BatchResult(0, 0, -1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能为负");
        assertThat(new SettlementService.BatchResult(0, 0, 0).empty()).isTrue();
        assertThat(new SettlementService.BatchResult(1, 0, 1).empty()).isFalse();
    }
}
