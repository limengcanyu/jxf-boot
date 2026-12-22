package org.asura.batch.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.asura.batch.service.dto.LaunchCommand;
import org.asura.batch.exception.ExecutionNotFoundException;
import org.asura.batch.exception.JobLaunchConflictException;
import org.asura.batch.exception.JobNotFoundException;
import org.asura.batch.web.dto.JobExecutionResponse;
import org.asura.batch.web.dto.JobInfoResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.stereotype.Service;

/**
 * job 的启动与查询。
 *
 * <p>Spring Batch 的 4 个受检异常在这里被翻译成 HTTP 语义：同参数重复启动、上次仍在跑、需要重启
 * 都属于"当前状态不允许"，统一 409；job 名不存在是 404；执行记录不存在也是 404。
 * 不翻译的话 {@code JobLauncher.run} 会一路抛到控制器，最终变成 500——
 * 而这几种情况都是调用方能纠正的，不该报成服务端错误。
 */
@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    private final JobLauncher jobLauncher;

    private final JobExplorer jobExplorer;

    private final Map<String, Job> jobs;

    public JobService(JobLauncher jobLauncher, JobExplorer jobExplorer, Map<String, Job> jobs) {
        this.jobLauncher = jobLauncher;
        this.jobExplorer = jobExplorer;
        this.jobs = jobs;
    }

    public List<JobInfoResponse> listJobs() {
        return jobs.keySet().stream()
                .sorted()
                .map(JobInfoResponse::new)
                .toList();
    }

    public JobExecutionResponse launch(String jobName, LaunchCommand command) {
        Job job = jobs.get(jobName);
        if (job == null) {
            throw new JobNotFoundException(jobName);
        }

        JobParameters parameters = new JobParametersBuilder()
                .addString("runId", command.runId())
                .toJobParameters();

        try {
            JobExecution execution = jobLauncher.run(job, parameters);
            log.info("启动 {}：executionId={}，runId={}，状态={}",
                    jobName, execution.getId(), command.runId(), execution.getStatus());
            return JobExecutionResponse.from(execution);
        } catch (JobInstanceAlreadyCompleteException | JobExecutionAlreadyRunningException
                | JobRestartException | InvalidJobParametersException exception) {
            throw new JobLaunchConflictException(jobName, conflictReason(exception, command.runId()));
        }
    }

    /**
     * 把 Spring Batch 的"拒绝启动"翻成一句调用方能照做的中文。
     *
     * <p>直接用 {@code exception.getMessage()} 会把框架原话漏给客户端：实测 409 回的是
     * 「job 无法启动：importPersonJob，A job instance already exists and is complete for identifying
     * parameters={JobParameter{name='runId', value=audit-1, ...}}.  If you want to run this job again,
     * change the parameters.」—— 一半中文一半英文，还把 Batch 内部参数对象的 toString 带了出去。
     */
    private static String conflictReason(Exception exception, String runId) {
        if (exception instanceof JobInstanceAlreadyCompleteException) {
            return "同参数（runId=" + runId + "）的运行已完成，如需重跑请换一个 runId";
        }
        if (exception instanceof JobExecutionAlreadyRunningException) {
            return "同参数（runId=" + runId + "）的运行仍在进行中，请稍后再查执行记录";
        }
        if (exception instanceof JobRestartException) {
            return "上次运行以不可重启的状态结束，请换一个 runId 重新开始";
        }
        return "参数不合规，runId 只能是字母、数字、下划线、短横线，长度 1~64";
    }

    public List<JobExecutionResponse> executions(String jobName) {
        if (!jobs.containsKey(jobName)) {
            throw new JobNotFoundException(jobName);
        }
        return jobExplorer.getJobInstances(jobName, 0, 20).stream()
                .flatMap(instance -> jobExplorer.getJobExecutions(instance).stream())
                .sorted(Comparator.comparingLong(JobExecution::getId).reversed())
                .map(JobExecutionResponse::from)
                .toList();
    }

    public JobExecutionResponse execution(long executionId) {
        JobExecution execution = jobExplorer.getJobExecution(executionId);
        if (execution == null) {
            throw new ExecutionNotFoundException(executionId);
        }
        return JobExecutionResponse.from(execution);
    }
}
