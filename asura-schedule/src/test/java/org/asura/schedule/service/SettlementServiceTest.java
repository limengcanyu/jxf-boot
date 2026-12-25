package org.asura.schedule.service;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ZERO, false,
                        ScheduleProperties.DEFAULT_ZONE)));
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
    @DisplayName("limit=0 是合法的空转：什么都不捞，也不该像负数那样抛")
    void zeroLimitIsNoOp() {
        SettlementService.BatchResult result = service.processBatch(0);

        assertThat(result.picked()).isZero();
        assertThat(result.succeeded()).isZero();
        assertThat(result.failed()).isZero();
        assertThat(repository.findAll()).extracting(SettlementRecord::status)
                .containsOnly(SettlementStatus.PENDING);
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
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 2, 3, Duration.ZERO, false,
                        ScheduleProperties.DEFAULT_ZONE)));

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
                new ScheduleProperties.Settlement("settlementJob", "0/2 * * * * ?", 5, 3, Duration.ofSeconds(30), false,
                        ScheduleProperties.DEFAULT_ZONE)));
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

    @Test
    @DisplayName("下游抛的不是自家异常也不能打断整批：每条各自记失败，剩余记录照常处理")
    void unexpectedRuntimeExceptionOnlyFailsOneRecord() {
        InMemorySettlementRepository mockRepository = mock(InMemorySettlementRepository.class);
        SettlementRecord first = pending("S-9", "ORD-9009", "10.00");
        SettlementRecord second = pending("S-10", "ORD-9010", "20.00");
        when(mockRepository.findRetryable(3, 10)).thenReturn(List.of(first, second));
        // 结算成功要落库时 DAO 抛异常（超时/连接断都长这样，不是 SettlementException）
        doThrow(new IllegalStateException("通道读超时"))
                .when(mockRepository).save(argThat(record -> record.status() == SettlementStatus.DONE));
        SettlementService mocked = new SettlementService(mockRepository, properties(3));

        SettlementService.BatchResult result = mocked.processBatch(10);

        assertThat(result.picked()).isEqualTo(2);
        assertThat(result.succeeded()).isZero();
        assertThat(result.failed()).isEqualTo(2);
        // 两条都被标成 FAILED 而不是让异常穿出去
        verify(mockRepository, times(2)).save(argThat(record -> record.status() == SettlementStatus.FAILED));
    }

    @Test
    @DisplayName("连失败状态都落不了库（库不可用）时只算这条失败，不冒泡打断整批")
    void failureStateSaveProblemDoesNotBreakBatch() {
        InMemorySettlementRepository mockRepository = mock(InMemorySettlementRepository.class);
        when(mockRepository.findRetryable(3, 10))
                .thenReturn(List.of(pending("S-9", "ORD-9009", "10.00"), pending("S-10", "ORD-9010", "20.00")));
        doThrow(new IllegalStateException("db down")).when(mockRepository).save(any());

        SettlementService mocked = new SettlementService(mockRepository, properties(3));

        SettlementService.BatchResult result = mocked.processBatch(10);

        assertThat(result.picked()).isEqualTo(2);
        assertThat(result.failed()).isEqualTo(2);
        assertThat(result.succeeded()).isZero();
    }

    @Test
    @DisplayName("单轮条数为负直接拒绝，不把 Stream.limit 的实现细节漏成 500")
    void negativeLimitRejected() {
        assertThatThrownBy(() -> service.processBatch(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("单轮条数不能为负");
    }

    private static SettlementRecord pending(String id, String orderNo, String amount) {
        return new SettlementRecord(id, orderNo, new BigDecimal(amount),
                SettlementStatus.PENDING, 0, null, Instant.now());
    }

    private static ScheduleProperties properties(int maxRetry) {
        return new ScheduleProperties(new ScheduleProperties.Settlement(
                "settlementJob", "0/2 * * * * ?", 5, maxRetry, Duration.ZERO, false,
                ScheduleProperties.DEFAULT_ZONE));
    }
}
