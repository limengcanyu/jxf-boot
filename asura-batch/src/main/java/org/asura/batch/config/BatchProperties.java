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
}
