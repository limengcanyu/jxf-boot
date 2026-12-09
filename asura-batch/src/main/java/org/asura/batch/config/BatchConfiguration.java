package org.asura.batch.config;

import java.nio.file.Path;

import javax.sql.DataSource;

import org.asura.batch.domain.Person;
import org.asura.batch.domain.repository.PersonRepository;
import org.asura.batch.job.cleanup.WorkDirCleanupTasklet;
import org.asura.batch.job.person.PersonImportJobListener;
import org.asura.batch.job.person.PersonItemProcessor;
import org.asura.batch.job.person.PersonSkipListener;
import org.asura.batch.job.pipeline.GenerateNumbersTasklet;
import org.asura.batch.job.pipeline.ScaleNumbersTasklet;
import org.asura.batch.job.pipeline.SummarizeTasklet;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.listener.ExecutionContextPromotionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.builder.TaskletStepBuilder;
import org.springframework.batch.infrastructure.item.database.JdbcBatchItemWriter;
import org.springframework.batch.infrastructure.item.database.builder.JdbcBatchItemWriterBuilder;
import org.springframework.batch.infrastructure.item.file.FlatFileItemReader;
import org.springframework.batch.infrastructure.item.file.FlatFileParseException;
import org.springframework.batch.infrastructure.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 三个 job 的装配。每个 job 演示一种形态：
 *
 * <ul>
 *   <li>{@code importPersonJob}：chunk 模式（读 CSV → 转换 → 批量写库），带跳过策略；</li>
 *   <li>{@code numberPipelineJob}：三个 tasklet 串成流水线，用文件传数据、用 ExecutionContext 传计数；</li>
 *   <li>{@code cleanupJob}：单个 tasklet，清理工作目录里的临时文件。</li>
 * </ul>
 *
 * <p>所有可变参数（chunk 大小、跳过上限、输入文件、工作目录）都来自 {@link BatchProperties}，
 * 不在代码里写死——写死的话集成测试只能改代码或改环境变量。
 */
@Configuration
@EnableConfigurationProperties(BatchProperties.class)
public class BatchConfiguration {

    private final BatchProperties properties;

    public BatchConfiguration(BatchProperties properties) {
        this.properties = properties;
    }

    // ---------------------------------------------------------------- importPersonJob

    /**
     * CSV 直接映射成 {@link Person}：不用 {@code BeanWrapperFieldSetMapper}，
     * 因为 record 没有无参构造和 setter，而自定义 FieldSetMapper 同时也让校验发生在读入阶段。
     */
    @Bean
    public FlatFileItemReader<Person> personReader() {
        return new FlatFileItemReaderBuilder<Person>()
                .name("personItemReader")
                .resource(new DefaultResourceLoader().getResource(properties.inputFile()))
                .delimited()
                .names("firstName", "lastName", "age")
                .fieldSetMapper(fieldSet -> new Person(
                        fieldSet.readString("firstName"),
                        fieldSet.readString("lastName"),
                        fieldSet.readInt("age")))
                .build();
    }

    /**
     * 参数映射用显式 lambda，不用 {@code BeanPropertyItemSqlParameterSourceProvider}：
     * 后者靠反射按属性名取值，record 的访问器叫 {@code firstName()} 而不是 {@code getFirstName()}，
     * 依赖它"恰好支持 record"不如把映射写清楚。
     */
    @Bean
    public JdbcBatchItemWriter<Person> personWriter(DataSource dataSource) {
        return new JdbcBatchItemWriterBuilder<Person>()
                .itemSqlParameterSourceProvider(person -> new MapSqlParameterSource()
                        .addValue("firstName", person.firstName())
                        .addValue("lastName", person.lastName())
                        .addValue("age", person.age()))
                .sql("INSERT INTO person (first_name, last_name, age, imported_at) "
                        + "VALUES (:firstName, :lastName, :age, CURRENT_TIMESTAMP)")
                .dataSource(dataSource)
                .build();
    }

    @Bean
    public Step importPersonStep(FlatFileItemReader<Person> personReader,
            JdbcBatchItemWriter<Person> personWriter,
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager) {
        return new StepBuilder("importPersonStep", jobRepository)
                .<Person, Person>chunk(properties.chunkSize(), transactionManager)
                .reader(personReader)
                .processor(new PersonItemProcessor())
                .writer(personWriter)
                .faultTolerant()
                // reader 会把 FieldSetMapper 里抛的异常包装成 FlatFileParseException，
                // 只写 IllegalArgumentException 是不生效的——实测脏行仍会让整个 job FAILED。
                .skip(FlatFileParseException.class)
                .skip(IllegalArgumentException.class)
                .skipLimit(properties.skipLimit())
                .listener(new PersonSkipListener())
                .build();
    }

    @Bean
    public Job importPersonJob(Step importPersonStep, JobRepository jobRepository,
            PersonRepository personRepository) {
        return new JobBuilder("importPersonJob", jobRepository)
                .start(importPersonStep)
                .listener(new PersonImportJobListener(personRepository))
                .build();
    }

    // ---------------------------------------------------------------- numberPipelineJob

    @Bean
    public Step generateNumbersStep(JobRepository jobRepository,
            PlatformTransactionManager transactionManager) {
        return new StepBuilder("generateNumbers", jobRepository)
                .tasklet(new GenerateNumbersTasklet(workDir(), properties.generateCount()), transactionManager)
                .build();
    }

    @Bean
    public Step scaleNumbersStep(JobRepository jobRepository,
            PlatformTransactionManager transactionManager) {
        return new StepBuilder("scaleNumbers", jobRepository)
                .tasklet(new ScaleNumbersTasklet(workDir()), transactionManager)
                .build();
    }

    /**
     * 最后一步把 {@code total} 提升到 job 级：不加这个 listener，step 结束后这个键就没了，
     * 只能靠日志猜结果。
     */
    @Bean
    public Step summarizeNumbersStep(JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            ExecutionContextPromotionListener totalPromotionListener) {
        TaskletStepBuilder builder = new StepBuilder("summarizeNumbers", jobRepository)
                .tasklet(new SummarizeTasklet(workDir()), transactionManager);
        builder.listener(totalPromotionListener);
        return builder.build();
    }

    @Bean
    public ExecutionContextPromotionListener totalPromotionListener() {
        ExecutionContextPromotionListener listener = new ExecutionContextPromotionListener();
        listener.setKeys(new String[] {SummarizeTasklet.TOTAL_KEY});
        return listener;
    }

    @Bean
    public Job numberPipelineJob(Step generateNumbersStep, Step scaleNumbersStep,
            Step summarizeNumbersStep, JobRepository jobRepository) {
        return new JobBuilder("numberPipelineJob", jobRepository)
                .start(generateNumbersStep)
                .next(scaleNumbersStep)
                .next(summarizeNumbersStep)
                .build();
    }

    // ---------------------------------------------------------------- cleanupJob

    @Bean
    public Step cleanWorkDirStep(JobRepository jobRepository,
            PlatformTransactionManager transactionManager) {
        return new StepBuilder("cleanWorkDir", jobRepository)
                .tasklet(new WorkDirCleanupTasklet(workDir()), transactionManager)
                .build();
    }

    @Bean
    public Job cleanupJob(Step cleanWorkDirStep, JobRepository jobRepository) {
        return new JobBuilder("cleanupJob", jobRepository)
                .start(cleanWorkDirStep)
                .build();
    }

    private Path workDir() {
        return Path.of(properties.workDir());
    }
}
