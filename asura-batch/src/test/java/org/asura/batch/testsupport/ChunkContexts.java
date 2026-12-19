package org.asura.batch.testsupport;

import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;

/**
 * tasklet 单测用的最小上下文。
 *
 * <p>tasklet 只通过 {@code chunkContext.getStepContext().getStepExecution().getExecutionContext()}
 * 和框架交互，所以不必起 Spring，也不必有真的 JobRepository——造一个 StepExecution 就够了。
 * 这样 tasklet 的文件读写逻辑可以在 {@code mvn test} 里几毫秒跑完，不必等集成阶段。
 */
public final class ChunkContexts {

    private ChunkContexts() {
    }

    public static ChunkContext forStep(String stepName) {
        JobInstance jobInstance = new JobInstance(1L, "testJob");
        JobExecution jobExecution = new JobExecution(1L, jobInstance,
                new JobParametersBuilder().toJobParameters());
        StepExecution stepExecution = new StepExecution(stepName, jobExecution);
        return new ChunkContext(new StepContext(stepExecution));
    }

    public static ExecutionContext context(ChunkContext chunkContext) {
        return chunkContext.getStepContext().getStepExecution().getExecutionContext();
    }
}
