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
 * 第三步：汇总结果既要落文件，也要放进 step 上下文（供 promotion listener 提升到 job 级）。
 * 只落文件的话，job 结束后想从 JobExecution 里读结果就读不到。
 */
class SummarizeTaskletTest {

    @TempDir
    Path workDir;

    @Test
    void sumsScaledNumbersIntoFileAndContext() throws Exception {
        Files.write(workDir.resolve(WorkFiles.SCALED), List.of("2", "4", "6"), StandardCharsets.UTF_8);
        ChunkContext chunkContext = ChunkContexts.forStep("summarizeNumbers");

        RepeatStatus status = new SummarizeTasklet(workDir).execute(null, chunkContext);

        assertThat(status).isEqualTo(RepeatStatus.FINISHED);
        assertThat(Files.readString(workDir.resolve(WorkFiles.SUMMARY), StandardCharsets.UTF_8))
                .contains("count=3")
                .contains("total=12");
        assertThat(ChunkContexts.context(chunkContext).getLong(SummarizeTasklet.TOTAL_KEY))
                .isEqualTo(12L);
    }

    @Test
    void countAndTotalUseTheSameFilter() throws Exception {
        // 文件里有空白行时，count 若按原始行数算就会与 total 的口径不一致
        Files.write(workDir.resolve(WorkFiles.SCALED), List.of("2", "", "4"), StandardCharsets.UTF_8);

        new SummarizeTasklet(workDir).execute(null, ChunkContexts.forStep("summarizeNumbers"));

        assertThat(Files.readString(workDir.resolve(WorkFiles.SUMMARY), StandardCharsets.UTF_8))
                .contains("count=2")
                .contains("total=6");
    }

    @Test
    void failsWhenUpstreamFileIsMissing() {
        assertThatThrownBy(() -> new SummarizeTasklet(workDir)
                .execute(null, ChunkContexts.forStep("summarizeNumbers")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(WorkFiles.SCALED);
    }
}
