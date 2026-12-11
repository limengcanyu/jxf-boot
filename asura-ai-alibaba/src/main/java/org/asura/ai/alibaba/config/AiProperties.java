package org.asura.ai.alibaba.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 模块自有配置，前缀 {@code asura.ai}。
 *
 * @param version 对外展示的版本号
 * @param memory  对话记忆
 * @param vector  向量检索
 */
@ConfigurationProperties(prefix = "asura.ai")
public record AiProperties(String version, Memory memory, Vector vector) {

    public AiProperties {
        version = (version == null || version.isBlank()) ? "1.0.0-SNAPSHOT" : version;
        memory = memory == null ? new Memory(50) : memory;
        vector = vector == null ? new Vector(256) : vector;
    }

    /**
     * @param maxHistory 每个会话保留的最大消息条数，超出后丢弃最早的
     */
    public record Memory(int maxHistory) {
        public Memory {
            maxHistory = maxHistory <= 0 ? 50 : maxHistory;
        }
    }

    /**
     * @param dimension 向量维度
     */
    public record Vector(int dimension) {
        public Vector {
            dimension = dimension <= 0 ? 256 : dimension;
        }
    }
}