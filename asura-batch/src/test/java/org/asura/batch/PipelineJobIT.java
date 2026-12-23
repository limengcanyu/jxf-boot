package org.asura.batch;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.IntStream;
import org.asura.batch.job.pipeline.SummarizeTasklet;
import org.asura.batch.job.pipeline.WorkFiles;
import org.asura.batch.service.JobService;
import org.asura.batch.service.dto.LaunchCommand;
import org.asura.batch.web.dto.JobExecutionResponse;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三个 tasklet 串成的流水线：每一步的产物文件 + 提升到 job 级的 {@code total}。
 *
 * <p>为什么盯 {@code total}：step 级 ExecutionContext 在 step 结束后就没了，
 * 只有 promotion listener 把它提升到 job 级才留得下来。删掉 listener，最后一条断言立刻红。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "asura.batch.work-dir=target/it-work/pipeline",
        "asura.batch.generate-count=10"
})
class PipelineJobIT extends AbstractMySQLIntegrationTest {

    @Autowired
    JobService jobService;

    @Autowired
    JobExplorer jobExplorer;

    private final Path workDir = Path.of("target/it-work/pipeline");

    @Test
    void runsThreeStepsAndPromotesTotalToJobScope() throws Exception {
        JobExecutionResponse response = jobService.launch("numberPipelineJob",
                new LaunchCommand("pipeline-" + System.nanoTime()));

        assertThat(response.status()).isEqualTo("COMPLETED");

        assertThat(Files.readAllLines(workDir.resolve(WorkFiles.NUMBERS), StandardCharsets.UTF_8))
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 10).mapToObj(Integer::toString).toList());
        assertThat(Files.readAllLines(workDir.resolve(WorkFiles.SCALED), StandardCharsets.UTF_8))
                .containsExactlyElementsOf(IntStream.rangeClosed(1, 10).mapToObj(i -> Integer.toString(i * 2)).toList());
        assertThat(Files.readString(workDir.resolve(WorkFiles.SUMMARY), StandardCharsets.UTF_8))
                .contains("count=10")
                .contains("total=110");

        // 库里确实有（listener 生效）……
        assertThat(jobExplorer.getJobExecution(response.executionId())
                .getExecutionContext()
                .getLong(SummarizeTasklet.TOTAL_KEY))
                .isEqualTo(110L);
        // ……而且 API 直接吐出来。tasklet 模式 read/write/skip 全是 0，
        // 不暴露 jobContext 的话响应里一个业务数字都没有，只能去读 summary.txt。
        assertThat(response.jobContext()).containsEntry(SummarizeTasklet.TOTAL_KEY, 110L);
        // tasklet 模式不读不写，计数为 0 是正常的——这条断言说明"结果"不在这三个字段里
        assertThat(response.readCount()).isZero();
        assertThat(response.writeCount()).isZero();
    }
}
