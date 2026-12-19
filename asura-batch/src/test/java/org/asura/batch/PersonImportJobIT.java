package org.asura.batch;

import java.util.UUID;
import org.asura.batch.domain.Person;
import org.asura.batch.domain.repository.PersonRepository;
import org.asura.batch.exception.JobLaunchConflictException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * chunk 模式的行为：读 CSV → 转大写 → 批量写库。
 *
 * <p>三个断言点：执行状态、读写计数、库里到底有什么。只断言"没抛异常"的话，
 * writer 的 SQL 写错列顺序都能过。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "asura.batch.work-dir=target/it-work/import"
})
class PersonImportJobIT extends AbstractMySQLIntegrationTest {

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
    void importsEveryRowAndUpperCasesNames() {
        JobExecutionResponse response = jobService.launch("importPersonJob", new LaunchCommand(runId()));

        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.exitCode()).isEqualTo("COMPLETED");
        assertThat(response.readCount()).isEqualTo(5);
        assertThat(response.writeCount()).isEqualTo(5);
        assertThat(response.skipCount()).isZero();
        assertThat(response.failures()).isEmpty();

        assertThat(personRepository.findAll()).containsExactly(
                new Person("JILL", "DOE", 24),
                new Person("JOE", "DOE", 31),
                new Person("JUSTIN", "DOE", 19),
                new Person("JANE", "DOE", 45),
                new Person("JOHN", "DOE", 38));
    }

    @Test
    void rejectsSameRunIdTwice() {
        String runId = runId();
        jobService.launch("importPersonJob", new LaunchCommand(runId));

        assertThatThrownBy(() -> jobService.launch("importPersonJob", new LaunchCommand(runId)))
                .isInstanceOf(JobLaunchConflictException.class);
        assertThat(personRepository.count()).isEqualTo(5);
    }

    @Test
    void differentRunIdImportsAgain() {
        jobService.launch("importPersonJob", new LaunchCommand(runId()));
        jobService.launch("importPersonJob", new LaunchCommand(runId()));

        // runId 只是"同一次运行"的识别参数，不是去重键：重复导入要靠调用方传稳定的 runId
        assertThat(personRepository.count()).isEqualTo(10);
    }

    @Test
    void recordsExecutionInJobRepository() {
        JobExecutionResponse response = jobService.launch("importPersonJob", new LaunchCommand(runId()));

        JobExecutionResponse fetched = jobService.execution(response.executionId());

        assertThat(fetched.executionId()).isEqualTo(response.executionId());
        assertThat(fetched.runId()).isEqualTo(response.runId());
        assertThat(fetched.status()).isEqualTo("COMPLETED");
    }

    private static String runId() {
        return "it-" + UUID.randomUUID();
    }
}
