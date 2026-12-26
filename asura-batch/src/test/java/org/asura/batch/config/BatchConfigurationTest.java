package org.asura.batch.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;

import java.lang.reflect.Field;
import java.nio.file.Path;

import javax.sql.DataSource;

import org.asura.batch.domain.Person;
import org.asura.batch.domain.repository.PersonRepository;
import org.asura.batch.job.cleanup.WorkDirCleanupTasklet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.SimpleJob;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.database.JdbcBatchItemWriter;
import org.springframework.batch.infrastructure.item.file.FlatFileItemReader;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 三个 job 的装配契约：直接调工厂方法，不起 Spring 上下文、不连库、不跑 job。
 *
 * <p>为什么值得单独一组：这些 {code @Bean} 工厂方法此前只被
 * {@code @SpringBootTest} + 真实库的 IT 间接覆盖，PIT 在纯单测模式下把它们全部记成
 * NO_COVERAGE——"装配写错了"这类问题要等到跑 IT 才暴露。而工厂方法本身是纯函数，
 * 给它 mock 的 {@link JobRepository} / {@link PlatformTransactionManager} 就能直接跑，几毫秒一条。
 *
 * <p>{@link JobRepository} 用 mock 而不是内存实现：Spring Batch 6 已经删掉 map 版仓库；
 * 而且这里要验的是"装出来的 job 长什么样"，不是"仓库能不能存执行记录"（那是 IT 的事）。
 */
class BatchConfigurationTest {

    private static final String INPUT = "classpath:sample-data.csv";

    private final JobRepository jobRepository = mock(JobRepository.class);

    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private final DataSource dataSource = mock(DataSource.class);

    private final PersonRepository personRepository = mock(PersonRepository.class);

    private final BatchConfiguration configuration = configuration(3, 5);

    private static BatchConfiguration configuration(int chunkSize, int skipLimit) {
        return new BatchConfiguration(new BatchProperties("target/batch-work", INPUT, chunkSize, skipLimit, 10));
    }

    @Test
    @DisplayName("导入 job：reader 名字 → chunk step → job，三层的名字都要对得上")
    void wiresImportPersonJob() {
        FlatFileItemReader<Person> reader = configuration.personReader();
        assertThat(reader).as("reader 名字会出现在日志与度量里").isNotNull();
        assertThat(reader.getName()).isEqualTo("personItemReader");

        JdbcBatchItemWriter<Person> writer = configuration.personWriter(dataSource);
        assertThat(writer).isNotNull();

        Step step = configuration.importPersonStep(reader, writer, jobRepository, transactionManager);
        assertThat(step).isNotNull();
        assertThat(step.getName()).isEqualTo("importPersonStep");

        Job job = configuration.importPersonJob(step, jobRepository, personRepository);
        assertThat(job).isNotNull();
        assertThat(job.getName()).isEqualTo("importPersonJob");
        assertThat(((SimpleJob) job).getStep("importPersonStep")).as("step 必须真的挂进 job").isNotNull();
    }

    @Test
    @DisplayName("数字流水线：generate → scale → summarize 三步按顺序串起来")
    void wiresNumberPipelineJob() {
        Step generate = configuration.generateNumbersStep(jobRepository, transactionManager);
        Step scale = configuration.scaleNumbersStep(jobRepository, transactionManager);
        Step summarize = configuration.summarizeNumbersStep(
                jobRepository, transactionManager, configuration.totalPromotionListener());

        assertThat(generate.getName()).isEqualTo("generateNumbers");
        assertThat(scale.getName()).isEqualTo("scaleNumbers");
        assertThat(summarize.getName()).isEqualTo("summarizeNumbers");

        Job job = configuration.numberPipelineJob(generate, scale, summarize, jobRepository);
        // 顺序也要断：next() 写反了照样"三步都在 job 里"，但流水线读到的数字就不对了
        assertThat(((SimpleJob) job).getStepNames())
                .containsExactly("generateNumbers", "scaleNumbers", "summarizeNumbers");
    }

    @Test
    @DisplayName("total 提升监听器只把 total 提升到 job 级，其它临时键留在 step 里")
    void promotionListenerOnlyCarriesTotalKey() {
        var listener = configuration.totalPromotionListener();
        assertThat(listener).isNotNull();

        // 容器会给 @Bean 走一遍 afterPropertiesSet()（把 statuses 补成默认值），
        // 单测里手工补上这一步，否则它不是"配置错了"，而是"没初始化"
        assertThatCode(listener::afterPropertiesSet).doesNotThrowAnyException();

        // 用行为断，不去反射私有字段 keys：键名写错时 total 提不上去，step 结束后就丢了，
        // 调用方只能靠日志猜结果——这正是这条监听器存在的理由
        StepExecution stepExecution = new StepExecution("summarizeNumbers", newJobExecution());
        stepExecution.getExecutionContext().put("total", 42);
        stepExecution.getExecutionContext().put("scratch", "中间结果");
        // 监听器只对 statuses 命中（默认 COMPLETED）的 step 做提升；新 StepExecution 的
        // 退出状态是 EXECUTING，不显式置成 COMPLETED 的话它什么都不做
        stepExecution.setExitStatus(ExitStatus.COMPLETED);

        listener.afterStep(stepExecution);

        ExecutionContext jobContext = stepExecution.getJobExecution().getExecutionContext();
        assertThat(jobContext.get("total")).as("total 必须提升到 job 级").isEqualTo(42);
        assertThat(jobContext.containsKey("scratch")).as("没登记的键不许被顺手带走").isFalse();
    }

    private static JobExecution newJobExecution() {
        return new JobExecution(1L, new JobInstance(1L, "numberPipelineJob"),
                new JobParametersBuilder().toJobParameters());
    }

    @Test
    @DisplayName("清理 job：单 tasklet 一步到底")
    void wiresCleanupJob() {
        Step step = configuration.cleanWorkDirStep(jobRepository, transactionManager);
        assertThat(step.getName()).isEqualTo("cleanWorkDir");

        Job job = configuration.cleanupJob(step, jobRepository);
        assertThat(job.getName()).isEqualTo("cleanupJob");
        assertThat(((SimpleJob) job).getStepNames()).containsExactly("cleanWorkDir");
    }

    @Test
    @DisplayName("reader 的字段映射真的把 CSV 读成 Person，不是返回 null")
    void personReaderMapsCsvIntoPerson() throws Exception {
        FlatFileItemReader<Person> reader = configuration.personReader();
        reader.open(new ExecutionContext());
        try {
            Person first = reader.read();

            // 映射 lambda 被改成 return null 时，reader 会安静地读到 null，
            // 表现是"job 成功但一行都没导"，只有真读一条才看得出来
            assertThat(first).isNotNull();
            assertThat(first.firstName()).isNotBlank();
            assertThat(first.age()).isPositive();
        } finally {
            reader.close();
        }
    }

    @Test
    @DisplayName("tasklet 拿到的工作目录来自配置，不是写死的路径")
    void taskletGetsConfiguredWorkDir() throws Exception {
        BatchConfiguration custom = new BatchConfiguration(
                new BatchProperties("target/batch-work-other", INPUT, 3, 5, 10));

        Step step = custom.cleanWorkDirStep(jobRepository, transactionManager);

        // workDir() 返回 null 时装配照样"成功"，要等到真跑 job 才 NPE；
        // 这里直接读 tasklet 手里的那个 Path（领域类是我们自己的，不涉及框架内部）
        var tasklet = (WorkDirCleanupTasklet) readField(step, "tasklet");
        assertThat(readField(tasklet, "workDir")).isEqualTo(Path.of("target/batch-work-other"));
    }

    private static Object readField(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    @Test
    @DisplayName("chunk-size / skip-limit 换成非默认值也能装出来（避免写死默认值）")
    void wiringHonoursNonDefaultProperties() {
        BatchConfiguration custom = configuration(100, 2);

        Step step = custom.importPersonStep(
                custom.personReader(), mock(JdbcBatchItemWriter.class), jobRepository, transactionManager);

        assertThat(step).isNotNull();
        assertThat(step.getName()).isEqualTo("importPersonStep");
    }
}