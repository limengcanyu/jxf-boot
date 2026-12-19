package org.asura.batch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 批处理参数。
 *
 * <p>这些值原本硬编码在 {@code BatchConfiguration} 里（chunk 大小 10、输入固定 {@code sample-data.csv}、
 * 删除目录写死 {@code ./target/test-outputs/test-dir}），换成配置项后才能在不改代码的前提下
 * 让集成测试换输入、换工作目录。
 */
@ConfigurationProperties("asura.batch")
public record BatchProperties(

        @DefaultValue("target/batch-work") String workDir,

        @DefaultValue("classpath:sample-data.csv") String inputFile,

        @DefaultValue("3") int chunkSize,

        @DefaultValue("5") int skipLimit,

        @DefaultValue("10") int generateCount) {

    /**
     * 配置项自己做下界校验，不靠 Spring Batch 在启动 job 时才抛。
     *
     * <p>{@code chunk-size=0} 会让 {@code StepBuilder.chunk(0)} 在**启动上下文**时抛异常，
     * 报错点离配置文件很远；{@code generate-count} 为负则安静地生成一个空文件，
     * 下游"成功地"算出 0。这两类错误都该在绑定配置的那一刻就拒绝。
     */
    public BatchProperties {
        if (workDir == null || workDir.isBlank()) {
            throw new IllegalArgumentException("asura.batch.work-dir 不能为空");
        }
        if (inputFile == null || inputFile.isBlank()) {
            throw new IllegalArgumentException("asura.batch.input-file 不能为空");
        }
        if (chunkSize < 1) {
            throw new IllegalArgumentException("asura.batch.chunk-size 必须 >= 1，实际：" + chunkSize);
        }
        if (skipLimit < 0) {
            throw new IllegalArgumentException("asura.batch.skip-limit 不能为负数，实际：" + skipLimit);
        }
        if (generateCount < 0) {
            throw new IllegalArgumentException("asura.batch.generate-count 不能为负数，实际：" + generateCount);
        }
    }
}
