package org.asura.batch;

import java.util.UUID;
import org.asura.batch.domain.repository.PersonRepository;
import org.asura.batch.service.JobService;
import org.asura.batch.service.dto.LaunchCommand;
import org.asura.batch.web.dto.JobExecutionResponse;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 跳过数超限时的失败快照：状态是 FAILED，但**原因必须说得出**。
 *
 * <p>六行全脏、{@code skip-limit=5}，第 6 次跳过抛 {@code SkipLimitExceededException}。
 * 这个异常只记在 <b>step</b> 级 {@code StepExecution#getFailureExceptions()} 里，
 * job 级 {@code JobExecution#getFailureExceptions()} 是空的——响应只读 job 级时，
 * 客户端拿到的是 {@code status=FAILED, skipCount=5, failures=[]}，
 * 只知道"挂了"，不知道为什么挂（这轮实测确认的问题）。改成 {@code getAllFailureExceptions()} 后才看得见。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "asura.batch.input-file=classpath:person-six-bad-rows.csv",
        "asura.batch.work-dir=target/it-work/skip-limit"
})
class PersonImportSkipLimitIT extends AbstractMySQLIntegrationTest {

    @Autowired
    JobService jobService;

    @Autowired
    PersonRepository personRepository;

    @Autowired
    JdbcClient jdbcClient;

    @BeforeEach
    void clearPersonTable() {
        jdbcClient.sql("DELETE FROM person").update();
    }

    @Test
    void reportsWhyTheJobFailed() {
        JobExecutionResponse response = jobService.launch("importPersonJob",
                new LaunchCommand("limit-" + UUID.randomUUID()));

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.skipCount()).isEqualTo(5);
        // 六行全部写不进去：跳过不落库，第 6 行直接让 step 失败
        assertThat(personRepository.findAll()).isEmpty();
        // 核心断言：原因来自 step 级，且说清了是什么异常
        assertThat(response.failures()).isNotEmpty();
        assertThat(response.failures()).anyMatch(failure -> failure.startsWith("SkipLimitExceededException"));
    }
}
