package org.asura.batch.job.cleanup;

import java.nio.file.Files;
import java.nio.file.Path;

import org.asura.batch.testsupport.ChunkContexts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.scope.context.ChunkContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 清理只删 {@code *.tmp}，其余文件必须留着——原实现删整个目录，一次误操作就能把流水线的中间结果全清掉。
 */
class WorkDirCleanupTaskletTest {

    @TempDir
    Path workDir;

    @Test
    void deletesOnlyTemporaryFiles() throws Exception {
        Files.writeString(workDir.resolve("a.tmp"), "x");
        Files.writeString(workDir.resolve("b.tmp"), "x");
        Files.writeString(workDir.resolve("keep.txt"), "x");
        ChunkContext chunkContext = ChunkContexts.forStep("cleanWorkDir");

        new WorkDirCleanupTasklet(workDir).execute(null, chunkContext);

        assertThat(workDir.resolve("a.tmp")).doesNotExist();
        assertThat(workDir.resolve("b.tmp")).doesNotExist();
        assertThat(workDir.resolve("keep.txt")).exists();
        assertThat(ChunkContexts.context(chunkContext).getInt(WorkDirCleanupTasklet.DELETED_KEY))
                .isEqualTo(2);
    }

    @Test
    void toleratesMissingWorkDir() throws Exception {
        Path missing = workDir.resolve("absent");
        ChunkContext chunkContext = ChunkContexts.forStep("cleanWorkDir");

        new WorkDirCleanupTasklet(missing).execute(null, chunkContext);

        assertThat(ChunkContexts.context(chunkContext).getInt(WorkDirCleanupTasklet.DELETED_KEY))
                .isZero();
    }
}
