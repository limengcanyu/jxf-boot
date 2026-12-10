package org.asura.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * URL 编码工具。
 */
class HttpUtilsTest {

    @Test
    @DisplayName("中文编码成 UTF-8 百分号形式")
    void encodeChinese() {
        assertThat(HttpUtils.encodeUtf8("动态导出")).isEqualTo("%E5%8A%A8%E6%80%81%E5%AF%BC%E5%87%BA");
    }

    @Test
    @DisplayName("空格编码为 %20 而不是 +，否则下载文件名里会多出加号")
    void encodeSpaceAsPercent20() {
        assertThat(HttpUtils.encodeUtf8("动态 导出")).isEqualTo("%E5%8A%A8%E6%80%81%20%E5%AF%BC%E5%87%BA");
    }

    @Test
    @DisplayName("保留字符按百分号编码，不会原样漏出去")
    void encodeReservedCharacters() {
        assertThat(HttpUtils.encodeUtf8("a&b=c?d")).isEqualTo("a%26b%3Dc%3Fd");
    }

    @Test
    @DisplayName("null 给出明确的空指针信息，而不是在 JDK 内部某行炸掉")
    void encodeNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> HttpUtils.encodeUtf8(null))
                .withMessageContaining("value");
    }
}