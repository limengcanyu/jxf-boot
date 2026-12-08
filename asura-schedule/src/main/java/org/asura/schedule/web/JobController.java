package org.asura.schedule.web;

import org.asura.schedule.service.SettlementJobAdmin;
import org.asura.schedule.web.dto.JobStatusView;
import org.asura.schedule.web.dto.TriggeredView;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * 任务管理入口。运维要的三件事都在这里：看一眼状态、临时补跑一次、出问题时先暂停。
 */
@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final SettlementJobAdmin admin;

    public JobController(SettlementJobAdmin admin) {
        this.admin = admin;
    }

    @GetMapping
    public JobStatusView status() {
        return JobStatusView.from(admin.status());
    }

    @GetMapping("/{jobName}")
    public JobStatusView status(@PathVariable String jobName) {
        return JobStatusView.from(admin.require(jobName));
    }

    /** 立即执行一次，不影响 cron。返回 202：任务已提交，结果在后台 */
    @PostMapping("/{jobName}/run-once")
    public ResponseEntity<TriggeredView> runOnce(@PathVariable String jobName) {
        admin.require(jobName);
        admin.runOnce();
        return ResponseEntity.accepted().body(new TriggeredView(admin.jobKey().getName(), Instant.now()));
    }

    @PostMapping("/{jobName}/pause")
    public JobStatusView pause(@PathVariable String jobName) {
        admin.require(jobName);
        admin.pause();
        return JobStatusView.from(admin.status());
    }

    @PostMapping("/{jobName}/resume")
    public JobStatusView resume(@PathVariable String jobName) {
        admin.require(jobName);
        admin.resume();
        return JobStatusView.from(admin.status());
    }
}