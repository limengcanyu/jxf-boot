package org.asura.batch.web;

import java.util.List;
import java.util.UUID;

import org.asura.batch.service.JobService;
import org.asura.batch.service.dto.LaunchCommand;
import org.asura.batch.web.dto.JobExecutionResponse;
import org.asura.batch.web.dto.JobInfoResponse;
import org.asura.batch.web.dto.LaunchJobRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/**
 * job 的 REST 入口。
 *
 * <p>启动改成 POST：原来用 {@code GET /launch/{jobName}} 触发，浏览器预取、链接预览、爬虫
 * 都会真的把 job 跑一遍。GET 只能读。
 */
@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;

    public JobController(JobService jobService) {
        this.jobService = jobService;
    }

    @GetMapping
    public List<JobInfoResponse> list() {
        return jobService.listJobs();
    }

    @PostMapping("/{name}/launch")
    public JobExecutionResponse launch(@PathVariable String name,
            @RequestBody(required = false) @Valid LaunchJobRequest request) {
        String runId = request == null || request.runId() == null || request.runId().isBlank()
                ? UUID.randomUUID().toString()
                : request.runId();
        return jobService.launch(name, new LaunchCommand(runId));
    }

    @GetMapping("/{name}/executions")
    public List<JobExecutionResponse> executions(@PathVariable String name) {
        return jobService.executions(name);
    }

    @GetMapping("/executions/{executionId}")
    public JobExecutionResponse execution(@PathVariable long executionId) {
        return jobService.execution(executionId);
    }
}
