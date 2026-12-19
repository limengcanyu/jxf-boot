package org.asura.schedule.web;

import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.asura.schedule.service.SettlementService;
import org.asura.schedule.web.dto.SettlementSummaryView;
import org.asura.schedule.web.dto.SettlementView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

/**
 * 结算单查询。配合 {@code /api/jobs} 一起看：任务在跑 ≠ 数据在处理，
 * 得能看到积压（PENDING/FAILED）与放弃（DEAD）的数量。
 */
@RestController
@RequestMapping("/api/settlements")
public class SettlementController {

    private final InMemorySettlementRepository repository;
    private final SettlementService settlementService;

    public SettlementController(InMemorySettlementRepository repository, SettlementService settlementService) {
        this.repository = repository;
        this.settlementService = settlementService;
    }

    /**
     * @param status 可选，按状态过滤；不传返回全部
     */
    @GetMapping
    public List<SettlementView> list(@RequestParam(required = false) SettlementStatus status) {
        return repository.findAll().stream()
                .filter(record -> status == null || record.status() == status)
                .sorted(Comparator.comparing(SettlementRecord::id))
                .map(SettlementView::from)
                .toList();
    }

    @GetMapping("/summary")
    public SettlementSummaryView summary() {
        var counts = repository.countByStatus();
        long total = counts.values().stream().mapToLong(Long::longValue).sum();
        return new SettlementSummaryView(counts, total);
    }

    /** 重置为种子数据，方便反复演示"从 PENDING 到 DONE/DEAD"的过程 */
    @PostMapping("/reset")
    public SettlementSummaryView reset() {
        settlementService.reset();
        return summary();
    }
}