package org.asura.batch.job.pipeline;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.asura.batch.job.pipeline.WorkFiles;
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
                .map(line -> Integer.toString(scale(Integer.parseInt(line.trim()))))
                .toList();
        Files.write(target, scaled, StandardCharsets.UTF_8);

        chunkContext.getStepContext()
                .getStepExecution()
                .getExecutionContext()
                .putInt(COUNT_KEY, scaled.size());

        log.info("放大 {} 行到 {}", scaled.size(), target);
        return RepeatStatus.FINISHED;
    }

    /**
     * 乘以 2，溢出就失败。
     *
     * <p>直接写 {@code value * 2} 时，1073741824 会安静地变成 -2147483648：
     * 第二步"成功"、第三步求和"成功"，最终产物却是负数。批处理最怕这种不报错的错，
     * 用 {@link Math#multiplyExact} 把它变成一次明确的 step FAILED。
     */
    private static int scale(int value) {
        try {
            return Math.multiplyExact(value, 2);
        } catch (ArithmeticException ex) {
            throw new IllegalStateException("数值乘以 2 溢出 int 范围：" + value, ex);
        }
    }
}
