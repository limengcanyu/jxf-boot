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
 * 流水线第二步：把 {@code numbers.txt} 的每行乘以 2 写入 {@code scaled.txt}。
 *
 * <p>输入文件不存在时直接失败（抛 {@code IllegalStateException}），不静默跳过：
 * 步骤顺序错了应该立刻暴露，而不是产出一个空结果让下一步"成功地"算成 0。
 */
public class ScaleNumbersTasklet implements Tasklet {

    public static final String COUNT_KEY = "scaledCount";

    private static final Logger log = LoggerFactory.getLogger(ScaleNumbersTasklet.class);

    private final Path workDir;

    public ScaleNumbersTasklet(Path workDir) {
        this.workDir = workDir;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws IOException {
        Path source = workDir.resolve(WorkFiles.NUMBERS);
        if (!Files.exists(source)) {
            throw new IllegalStateException("缺少上游文件：" + source.toAbsolutePath());
        }

        List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
        Path target = workDir.resolve(WorkFiles.SCALED);
        List<String> scaled = lines.stream()
                .filter(line -> !line.isBlank())
                .map(line -> Integer.toString(Integer.parseInt(line.trim()) * 2))
                .toList();
        Files.write(target, scaled, StandardCharsets.UTF_8);

        chunkContext.getStepContext()
                .getStepExecution()
                .getExecutionContext()
                .putInt(COUNT_KEY, scaled.size());

        log.info("放大 {} 行到 {}", scaled.size(), target);
        return RepeatStatus.FINISHED;
    }
}
