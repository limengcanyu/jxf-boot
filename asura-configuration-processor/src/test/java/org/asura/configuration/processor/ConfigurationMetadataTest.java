package org.asura.configuration.processor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 元数据是这模块唯一的存在理由：没有它，IDE 里写 {@code processor.} 不会有任何提示。
 *
 * <p>这份 JSON 由 {@code spring-boot-configuration-processor} 在编译期生成，位置固定在
 * {@code target/classes/META-INF/spring-configuration-metadata.json}。父 POM 声明了
 * {@code annotationProcessorPaths} 之后 processor 不再自动发现，忘了在 pom 里追加就什么都不生成——
 * 而且编译一点错都不报，所以这里必须有一条测试盯着。</p>
 */
class ConfigurationMetadataTest {

    private static final String METADATA_PATH = "META-INF/spring-configuration-metadata.json";

    private static String metadata() throws IOException {
        try (InputStream in = ConfigurationMetadataTest.class.getClassLoader().getResourceAsStream(METADATA_PATH)) {
            assertThat(in).as("classpath 上没有 %s，processor 没生成元数据", METADATA_PATH).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("元数据里有 processor.name，类型与默认值都对")
    void processorNameIsDocumented() throws IOException {
        String json = metadata();

        assertThat(json).contains("\"name\": \"processor.name\"");
        assertThat(json).contains("\"type\": \"java.lang.String\"");
        assertThat(json).contains("\"defaultValue\": \"asura\"");
    }

    @Test
    @DisplayName("元数据里有 async.task 的四个键，默认值来自 @DefaultValue")
    void asyncTaskPropertiesAreDocumented() throws IOException {
        String json = metadata();

        assertThat(json).contains("\"name\": \"async.task.core-pool-size\"");
        assertThat(json).contains("\"name\": \"async.task.max-pool-size\"");
        assertThat(json).contains("\"name\": \"async.task.queue-capacity\"");
        assertThat(json).contains("\"name\": \"async.task.thread-name-prefix\"");
        assertThat(json).contains("\"defaultValue\": 200");
    }

    @Test
    @DisplayName("两个前缀都注册成了 group，IDE 才会按前缀提示")
    void groupsAreRegistered() throws IOException {
        String json = metadata();

        assertThat(json).contains("\"name\": \"processor\"");
        assertThat(json).contains("\"name\": \"async.task\"");
    }

    @Test
    @DisplayName("描述里没有残留的 Javadoc 标签，IDE 展示才干净")
    void descriptionsHaveNoJavadocMarkup() throws IOException {
        assertThat(metadata()).doesNotContain("{@code", "{@link");
    }

}