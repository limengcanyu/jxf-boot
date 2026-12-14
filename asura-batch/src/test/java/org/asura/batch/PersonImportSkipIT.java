package org.asura.batch;

import java.util.UUID;
import org.asura.batch.domain.Person;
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
 * 跳过策略的行为：CSV 里有一行 age=-5，读入阶段被 {@link Person} 的构造校验拦下，
 * 记一次 skip 之后继续读后面的行——job 仍然是 COMPLETED。
 *
 * <p>这条用例钉住的是"坏数据不能让整批失败"：把 {@code faultTolerant().skip(...)} 删掉，
 * job 会变 FAILED、库里只剩 1 行，断言立刻红。
 *
 * <p>另一个坑：reader 会把 FieldSetMapper 抛的异常包装成 {@code FlatFileParseException}，
 * 只声明 {@code skip(IllegalArgumentException.class)} 不生效（第一次跑就是 FAILED），必须两个都声明。
 * 被跳过的行不计入 readCount，所以读=2、写=2、跳过=1。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "asura.batch.input-file=classpath:person-with-bad-rows.csv",
        "asura.batch.work-dir=target/it-work/skip"
})
class PersonImportSkipIT extends AbstractMySQLIntegrationTest {

    @Autowired
    JobService jobService;

    @Autowired
    PersonRepository personRepository;

    @Autowired
    JdbcClient jdbcClient;

    /**
     * 四个 IT 共用同一个容器与同一个库（asura_test），person 表的状态会在类之间串。
     * 断言"只剩两行"之前必须先清干净，否则谁先跑谁影响谁。
     */
    @BeforeEach
    void clearPersonTable() {
        jdbcClient.sql("DELETE FROM person").update();
    }

    @Test
    void skipsBadRowAndKeepsGoing() {
        JobExecutionResponse response = jobService.launch("importPersonJob",
                new LaunchCommand("skip-" + UUID.randomUUID()));

        assertThat(response.status()).isEqualTo("COMPLETED");
        assertThat(response.readCount()).isEqualTo(2);
        assertThat(response.writeCount()).isEqualTo(2);
        assertThat(response.skipCount()).isEqualTo(1);
        assertThat(personRepository.findAll()).containsExactly(
                new Person("ALICE", "SMITH", 30),
                new Person("CAROL", "JONES", 28));
    }
}
