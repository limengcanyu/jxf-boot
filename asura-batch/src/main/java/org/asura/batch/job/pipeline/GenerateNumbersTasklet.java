package org.asura.batch.job.pipeline;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.asura.batch.job.pipeline.support.WorkFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

/**
 * 流水线第一步：生成 1..N 写入 {@code numbers.txt}。
 *
 * <p>三个 tasklet 之间不共享 Java 对象，只通过两部分通信：文件（数据）和 {@code ExecutionContext}（计数）。
 * 这是 tasklet 步骤之间传值最稳的方式——把对象放进静态字段或单例 bean，重启和并发都会出错。
 */
public class GenerateNumbersTasklet implements Tasklet {

    /** 下游步骤读这个键，名字集中在本类，避免两处字符串对不上。 */
    public static final String COUNT_KEY = "numberCount";

    private static final Logger log = LoggerFactory.getLogger(GenerateNumbersTasklet.class);

    private final Path workDir;

    private final int count;

    public GenerateNumbersTasklet(Path workDir, int count) {
        this.workDir = workDir;
        this.count = count;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws IOException {
        Files.createDirectories(workDir);
        Path target = workDir.resolve(WorkFiles.NUMBERS);

        try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            for (int i = 1; i <= count; i++) {
                writer.write(Integer.toString(i));
                writer.newLine();
            }
        }

        chunkContext.getStepContext()
                .getStepExecution()
                .getExecutionContext()
                .putInt(COUNT_KEY, count);

        log.info("生成 {} 行数字到 {}", count, target);
        return RepeatStatus.FINISHED;
    }
}
