package org.asura.batch.job.person;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.asura.batch.domain.repository.PersonRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;

/**
 * job 结束时那句汇总日志：读 / 写 / 跳过三个数字都来自 step 执行记录。
 *
 * <p>这三个数字是排查"导入为什么少了几行"的第一手线索（脏行被跳过、写入失败、
 * 读到但没写），算错了比不打印更糟——会把人引到错误的结论上。断言只能落在日志上，
 * 所以用 ListAppender 抓出格式化后的整句。
 */
class PersonImportJobListenerTest {

    @Test
    @DisplayName("多个 step 的读写跳过数各自累加，并带上库内总行数")
    void accumulatesCountersAcrossSteps() {
        PersonRepository personRepository = mock(PersonRepository.class);
        when(personRepository.count()).thenReturn(97L);

        JobExecution jobExecution = new JobExecution(1L, new JobInstance(1L, "importPersonJob"),
                new JobParametersBuilder().toJobParameters());
        jobExecution.addStepExecutions(List.of(
                stepExecution(jobExecution, "readCsv", 10, 9, 1),
                stepExecution(jobExecution, "retryDirtyRows", 5, 4, 2)));

        String message = loggedBy(() -> new PersonImportJobListener(personRepository).afterJob(jobExecution));

        assertThat(message)
                .contains("读=15").contains("写=13").contains("跳过=3").contains("库内共 97 行");
    }

    private static StepExecution stepExecution(JobExecution jobExecution, String name,
            int read, int written, int skipped) {
        StepExecution stepExecution = new StepExecution(name, jobExecution);
        stepExecution.setReadCount(read);
        stepExecution.setWriteCount(written);
        // Batch 6 把跳过计数拆成读/写/处理三份，getSkipCount() 是三者之和
        stepExecution.setReadSkipCount(skipped);
        return stepExecution;
    }

    private static String loggedBy(Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(PersonImportJobListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.startsWith("importPersonJob 结束"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("没打出 job 汇总日志"));
    }
}
