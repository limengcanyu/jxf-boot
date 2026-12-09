package org.asura.batch.job.person;

import org.asura.batch.domain.repository.PersonRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.step.StepExecution;

/**
 * job 结束后汇总一次：读了多少、写了多少、跳过多少、库里最终几行。
 *
 * <p>原来的监听器在 afterJob 里把整张表查出来逐行打日志——行数一多日志就淹了。
 * 现在只打一行汇总 + 总量，明细交给 {@code GET /api/persons}。
 */
public class PersonImportJobListener implements JobExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(PersonImportJobListener.class);

    private final PersonRepository personRepository;

    public PersonImportJobListener(PersonRepository personRepository) {
        this.personRepository = personRepository;
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        long read = 0;
        long written = 0;
        long skipped = 0;
        for (StepExecution stepExecution : jobExecution.getStepExecutions()) {
            read += stepExecution.getReadCount();
            written += stepExecution.getWriteCount();
            skipped += stepExecution.getSkipCount();
        }
        log.info("importPersonJob 结束：状态={}，读={}，写={}，跳过={}，库内共 {} 行",
                jobExecution.getStatus(), read, written, skipped, personRepository.count());
    }
}
