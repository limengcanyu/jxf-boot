package org.asura.batch.job.pipeline;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.asura.batch.job.pipeline.WorkFiles;
import org.asura.batch.testsupport.ChunkContexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 第二步：乘法要对、空白行要跳过、上游缺失要炸。
 *
 * <p>最后一条是关键：原实现遇到缺失的中间文件会静默产出一个空结果，
 * 让"顺序错了"表现成"结果算成 0"，比直接失败难查得多。
 */
class ScaleNumbersTaskletTest {

    @TempDir
    Path workDir;

    @Test
    void failsLoudlyOnOverflowInsteadOfWritingNegativeNumbers() throws Exception {
        // 1073741824 * 2 在 int 里是 -2147483648：静默溢出会让第二步"成功"、第三步求和"成功"，
        // 产物却是负数。批处理宁可让这一步 FAILED，也不要产出一个看起来正常的结果。
        Files.write(workDir.resolve(WorkFiles.NUMBERS), List.of("1073741824"), StandardCharsets.UTF_8);

        assertThatThrownBy(() -> new ScaleNumbersTasklet(workDir)
                .execute(null, ChunkContexts.forStep("scaleNumbers")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("溢出");
    }

    @Test
    void doublesEachLineAndSkipsBlanks() throws Exception {
        Files.write(workDir.resolve(WorkFiles.NUMBERS), List.of("1", "", "3", "5"),
                StandardCharsets.UTF_8);
        ChunkContext chunkContext = ChunkContexts.forStep("scaleNumbers");

        RepeatStatus status = new ScaleNumbersTasklet(workDir).execute(null, chunkContext);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        assertThat(Files.readAllLines(workDir.resolve(WorkFiles.SCALED), StandardCharsets.UTF_8))
                .containsExactly("2", "6", "10");
        assertThat(ChunkContexts.context(chunkContext).getInt(ScaleNumbersTasklet.COUNT_KEY))
                .isEqualTo(3);
    }

    @Test
    void failsWhenUpstreamFileIsMissing() {
        assertThatThrownBy(() -> new ScaleNumbersTasklet(workDir)
                .execute(null, ChunkContexts.forStep("scaleNumbers")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(WorkFiles.NUMBERS);
    }
}
