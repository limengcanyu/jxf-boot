package org.asura.batch.job.cleanup;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;

/**
 * 清理工作目录里的临时文件（{@code *.tmp}），其余文件保留。
 *
 * <p>原实现删的是整个目录下的所有文件，且目录写死成 {@code ./target/test-outputs/test-dir}——
 * 目录不存在就只打一条 warn 然后"成功"结束，等于一个永远空跑的 job。
 * 现在目录来自配置，只删明确的临时后缀，并把删除数量记进 step 上下文。
 */
public class WorkDirCleanupTasklet implements Tasklet {

    public static final String DELETED_KEY = "deletedCount";

    private static final Logger log = LoggerFactory.getLogger(WorkDirCleanupTasklet.class);

    private final Path workDir;

    public WorkDirCleanupTasklet(Path workDir) {
        this.workDir = workDir;
    }

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws IOException {
        int deleted = 0;
        if (Files.isDirectory(workDir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(workDir, "*.tmp")) {
                for (Path file : stream) {
                    Files.delete(file);
                    deleted++;
                }
            }
        } else {
            log.info("工作目录 {} 不存在，无需清理", workDir.toAbsolutePath());
        }

        chunkContext.getStepContext()
                .getStepExecution()
                .getExecutionContext()
                .putInt(DELETED_KEY, deleted);

        log.info("清理完成，删除 {} 个临时文件", deleted);
        return RepeatStatus.FINISHED;
    }
}
