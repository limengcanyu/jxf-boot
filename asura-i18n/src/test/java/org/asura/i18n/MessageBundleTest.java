package org.asura.i18n;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 三份资源文件本身的体检，不启容器。
 *
 * <p>这个模块最大的问题就是资源文件坏了而没人发现：{@code messages_zh_CN.properties}
 * 整份是问号、{@code messages_en_US.properties} 是空文件，而启动校验一直是绿的。
 * 所以这里直接对文件做断言，绕开 MessageSource。
 */
class MessageBundleTest {

    private static final List<String> BUNDLES = List.of(
            "i18n/messages.properties",
            "i18n/messages_en_US.properties",
            "i18n/messages_zh_CN.properties");

    @Test
    @DisplayName("三份资源文件的 key 集合完全一致")
    void allBundlesShareSameKeys() {
        Set<String> baseline = null;
        for (String bundle : BUNDLES) {
            Set<String> keys = new TreeSet<>(load(bundle).stringPropertyNames());
            if (baseline == null) {
                baseline = keys;
            } else {
                assertThat(keys)
                        .as("%s 的 key 必须和 messages.properties 一致", bundle)
                        .isEqualTo(baseline);
            }
        }
        assertThat(baseline).as("资源文件不能是空的").isNotEmpty();
    }

    @Test
    @DisplayName("任何一份资源文件里都不能出现问号乱码")
    void noQuestionMarkGarbage() {
        for (String bundle : BUNDLES) {
            Properties properties = load(bundle);
            for (String key : properties.stringPropertyNames()) {
                String value = properties.getProperty(key);
                assertThat(value)
                        .as("%s 的 %s 是乱码", bundle, key)
                        .doesNotContain("?")
                        .isNotBlank();
            }
        }
    }

    @Test
    @DisplayName("中文资源里确实有中文字符")
    void chineseBundleHasChinese() {
        Properties zh = load("i18n/messages_zh_CN.properties");

        assertThat(zh.getProperty("enum.status.success")).isEqualTo("成功");
        assertThat(zh.getProperty("enum.type.pay")).isEqualTo("支付");
        assertThat(zh.getProperty("enum.error.param")).isEqualTo("参数格式错误");
    }

    @Test
    @DisplayName("英文资源与默认资源内容相同，改一处必须改两处")
    void englishBundleMatchesDefault() {
        Properties defaults = load("i18n/messages.properties");
        Properties en = load("i18n/messages_en_US.properties");

        for (String key : defaults.stringPropertyNames()) {
            assertThat(en.getProperty(key))
                    .as("messages_en_US.properties 的 %s 与默认资源不一致", key)
                    .isEqualTo(defaults.getProperty(key));
        }
        assertThat(en.getProperty("enum.status.success")).isEqualTo("Success");
    }

    @Test
    @DisplayName("带占位符的文案保留了 {0} {1}，MessageFormat 才填得进去")
    void placeholderMessagesKeepIndexes() {
        Properties defaults = load("i18n/messages.properties");
        Properties zh = load("i18n/messages_zh_CN.properties");

        assertThat(defaults.getProperty("enum.status.success.param")).contains("{0}", "{1}");
        assertThat(zh.getProperty("enum.status.success.param")).contains("{0}", "{1}");
        assertThat(zh.getProperty("enum.type.pay.param")).contains("{0}");
    }

    private static Properties load(String path) {
        try (InputStream in = MessageBundleTest.class.getClassLoader().getResourceAsStream(path)) {
            assertThat(in).as("找不到资源文件 %s", path).isNotNull();
            Properties properties = new Properties();
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            return properties;
        } catch (IOException e) {
            throw new IllegalStateException("读取 " + path + " 失败", e);
        }
    }
}