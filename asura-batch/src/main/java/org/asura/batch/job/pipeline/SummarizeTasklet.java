package org.asura.batch.job.pipeline;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.asura.batch.job.pipeline.support.WorkFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

/**
 * 流水线第三步：把 {@code scaled.txt} 求和写入 {@code summary.txt}，并把结果放进 step 的
 * {@code ExecutionContext}，由 promotion listener 提升到 job 级。
 *
 * <p>step 级的键默认在 step 结束后就丢了，只有被提升到 job 级（或写进 JobExecution）才留得下来。
 * 这是"三步跑完了，但最后看不到中间结果"的常见原因。
 */
public class SummarizeTasklet implements Tasklet {

    public static final String TOTAL_KEY = "total";

    private static final Logger log = LoggerFactory.getLogger(SummarizeTasklet.class);

    private final Path workDir;

    public SummarizeTasklet(Path workDir) {
        this.workDir = workDir;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws IOException {
        Path source = workDir.resolve(WorkFiles.SCALED);
        if (!Files.exists(source)) {
            throw new IllegalStateException("缺少上游文件：" + source.toAbsolutePath());
        }

        List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
        long total = lines.stream()
                .filter(line -> !line.isBlank())
                .mapToLong(line -> Long.parseLong(line.trim()))
                .sum();

        Path target = workDir.resolve(WorkFiles.SUMMARY);
        Files.writeString(target, "count=" + lines.size() + System.lineSeparator()
                + "total=" + total + System.lineSeparator(), StandardCharsets.UTF_8);

        chunkContext.getStepContext()
                .getStepExecution()
                .getExecutionContext()
                .putLong(TOTAL_KEY, total);

        log.info("汇总 {} 行，合计 {}，写入 {}", lines.size(), total, target);
        return RepeatStatus.FINISHED;
    }
}
