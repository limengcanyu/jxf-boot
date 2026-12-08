package org.asura.schedule.service;

import org.asura.schedule.config.ScheduleProperties;
import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.asura.schedule.service.exception.SettlementException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * 结算批处理。纯业务，不碰 Quartz——这样它可以脱离调度框架直接单测。
 * <p>
 * 三条规则值得照抄：
 * <ol>
 *   <li><b>逐条兜异常</b>：一条对账不平不能让整批停下，也不能把已成功的记录回滚掉；</li>
 *   <li><b>失败计数落库</b>：重试次数必须持久化，否则进程重启后永远从 0 开始，死循环打下游；</li>
 *   <li><b>超过上限转 DEAD</b>：自动重试有尽头，剩下的交给人工，别让一条坏数据拖住整个队列。</li>
 * </ol>
 */
@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);

    private final InMemorySettlementRepository repository;
    private final ScheduleProperties properties;

    public SettlementService(InMemorySettlementRepository repository, ScheduleProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    /**
     * 处理一批待结算记录。返回本轮统计，调用方（Job）用它记执行日志。
     */
    public BatchResult processBatch() {
        return processBatch(properties.settlement().batchSize());
    }

    /**
     * 处理一批待结算记录，条数由调用方指定（测试与"临时补跑少量"会用到）。
     */
    public BatchResult processBatch(int limit) {
        ScheduleProperties.Settlement config = properties.settlement();
        List<SettlementRecord> batch = repository.findRetryable(config.maxRetry(), limit);
        int succeeded = 0;
        int failed = 0;
        for (SettlementRecord record : batch) {
            if (settleOne(record, config)) {
                succeeded++;
            } else {
                failed++;
            }
        }
        if (!batch.isEmpty()) {
            log.info("结算批处理完成：取到 {} 条，成功 {} 条，失败 {} 条", batch.size(), succeeded, failed);
        }
        return new BatchResult(batch.size(), succeeded, failed);
    }

    private boolean settleOne(SettlementRecord record, ScheduleProperties.Settlement config) {
        try {
            Thread.sleep(config.perRecordMillis().toMillis());
            // 模拟下游拒绝：真实项目里这里是调用支付/清算通道，失败原因来自响应码
            if (record.orderNo().endsWith("ERR")) {
                throw new SettlementException("对账不平，通道拒绝：" + record.orderNo());
            }
            repository.save(record.done());
            return true;
        } catch (SettlementException ex) {
            SettlementRecord updated = record.failed(ex.getMessage(), config.maxRetry());
            repository.save(updated);
            // DEAD 要单独告警：它不会再被自动重试，只能人工处理
            if (updated.status() == SettlementStatus.DEAD) {
                log.error("结算单 {} 已达重试上限（{} 次），转人工处理", record.id(), updated.attempts());
            } else {
                log.warn("结算单 {} 第 {} 次失败，下一轮重试：{}", record.id(), updated.attempts(), ex.getMessage());
            }
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("结算批处理被中断", ex);
        }
    }

    public void reset() {
        repository.reset();
    }

    /**
     * 一轮批处理的统计。
     *
     * @param picked    本轮取到的条数（可能因上限为 0）
     * @param succeeded 成功条数
     * @param failed    失败条数
     */
    public record BatchResult(int picked, int succeeded, int failed) {

        public BatchResult {
            if (picked < 0 || succeeded < 0 || failed < 0) {
                throw new IllegalArgumentException("统计值不能为负");
            }
        }

        public boolean empty() {
            return picked == 0;
        }
    }
}