package org.asura.batch.job.pipeline;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.asura.batch.job.pipeline.support.WorkFiles;
import org.asura.batch.support.ChunkContexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 第一步 tasklet：文件内容 + 写进 ExecutionContext 的计数，两样都要断言——
 * 下游步骤只认这两个东西。
 */
class GenerateNumbersTaskletTest {

    @TempDir
    Path workDir;

    @Test
    void writesNumbersAndPublishesCount() throws Exception {
        ChunkContext chunkContext = ChunkContexts.forStep("generateNumbers");

        RepeatStatus status = new GenerateNumbersTasklet(workDir, 5).execute(null, chunkContext);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        assertThat(Files.readAllLines(workDir.resolve(WorkFiles.NUMBERS), StandardCharsets.UTF_8))
                .containsExactly("1", "2", "3", "4", "5");
        assertThat(ChunkContexts.context(chunkContext).getInt(GenerateNumbersTasklet.COUNT_KEY))
                .isEqualTo(5);
    }

    @Test
    void createsWorkDirWhenMissing() throws Exception {
        Path nested = workDir.resolve("a/b/c");

        new GenerateNumbersTasklet(nested, 1).execute(null, ChunkContexts.forStep("generateNumbers"));

        assertThat(Files.exists(nested.resolve(WorkFiles.NUMBERS))).isTrue();
    }
}
