package org.asura.schedule.persist;

import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内存仓储的查询语义：排序、条数上限、状态统计。Service 的批处理正确性建立在它们之上。
 */
class InMemorySettlementRepositoryTest {

    private InMemorySettlementRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemorySettlementRepository();
    }

    @Test
    @DisplayName("种子数据 6 笔，全部 PENDING")
    void seedsSixPendingRecords() {
        assertThat(repository.findAll()).hasSize(6);
        assertThat(repository.countByStatus().get(SettlementStatus.PENDING)).isEqualTo(6);
        assertThat(repository.countByStatus().get(SettlementStatus.DONE)).isZero();
    }

    @Test
    @DisplayName("findRetryable 按 id 升序取前 limit 条")
    void findRetryableSortedAndLimited() {
        List<SettlementRecord> batch = repository.findRetryable(3, 3);

        assertThat(batch).extracting(SettlementRecord::id).containsExactly("S-1", "S-2", "S-3");
    }

    @Test
    @DisplayName("DONE / DEAD 不会被 findRetryable 捞出")
    void terminalRecordsAreExcluded() {
        repository.save(record("S-1", SettlementStatus.DONE, 0));
        repository.save(record("S-2", SettlementStatus.DEAD, 3));

        assertThat(repository.findRetryable(3, 10))
                .extracting(SettlementRecord::id)
                .doesNotContain("S-1", "S-2");
    }

    @Test
    @DisplayName("attempts 达到上限的记录不再可捞")
    void exhaustedAttemptsExcluded() {
        repository.save(record("S-1", SettlementStatus.PENDING, 3));

        assertThat(repository.findRetryable(3, 10)).extracting(SettlementRecord::id).doesNotContain("S-1");
    }

    @Test
    @DisplayName("find 命中与未命中")
    void findReturnsOptional() {
        assertThat(repository.find("S-4")).get().extracting(SettlementRecord::orderNo).isEqualTo("ORD-1004ERR");
        assertThat(repository.find("nope")).isEmpty();
    }

    @Test
    @DisplayName("save 覆盖同 id 的记录")
    void saveOverwrites() {
        repository.save(record("S-1", SettlementStatus.DONE, 1));

        assertThat(repository.find("S-1").orElseThrow().status()).isEqualTo(SettlementStatus.DONE);
        assertThat(repository.findAll()).hasSize(6);
    }

    @Test
    @DisplayName("reset 把数据恢复成种子状态")
    void resetRestoresSeed() {
        repository.save(record("S-1", SettlementStatus.DEAD, 9));
        // 种子之外的新记录：只覆盖同 id 的话，删掉 store.clear() 也看不出来
        repository.save(record("S-99", SettlementStatus.DONE, 0));
        repository.reset();

        assertThat(repository.find("S-1").orElseThrow().status()).isEqualTo(SettlementStatus.PENDING);
        assertThat(repository.find("S-99")).as("reset 必须把非种子记录一起清掉").isEmpty();
        assertThat(repository.findAll()).hasSize(6);
    }

    @Test
    @DisplayName("countByStatus 四种状态都给值（零也要有键），countByStatuses 按集合计数")
    void statusCounts() {
        repository.save(record("S-1", SettlementStatus.DONE, 0));
        repository.save(record("S-2", SettlementStatus.FAILED, 1));
        repository.save(record("S-3", SettlementStatus.DEAD, 3));

        var counts = repository.countByStatus();
        assertThat(counts).containsKeys(SettlementStatus.values());
        assertThat(counts.get(SettlementStatus.DONE)).isEqualTo(1);
        assertThat(counts.get(SettlementStatus.FAILED)).isEqualTo(1);
        assertThat(counts.get(SettlementStatus.DEAD)).isEqualTo(1);

        assertThat(repository.countByStatuses(Set.of(SettlementStatus.DONE, SettlementStatus.DEAD))).isEqualTo(2);
    }

    private static SettlementRecord record(String id, SettlementStatus status, int attempts) {
        return new SettlementRecord(id, "ORD-" + id, new BigDecimal("1.00"), status, attempts, null, Instant.now());
    }
}