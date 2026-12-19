package org.asura.mybatis.plus.audit;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 请求头中文还原。核心是把"UTF-8 字节被当成 latin-1 解一遍"的值还原回去，
 * 同时保证纯 ASCII 和本来就是 latin-1 的值不被改坏。
 */
class HeaderTextTest {

    /** 模拟容器：把 UTF-8 字节按 ISO-8859-1 逐个字符解出来 */
    private static String asContainerSees(String text) {
        return new String(text.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    @Test
    void asciiPassesThroughUnchanged() {
        assertThat(HeaderText.decode("ops-1")).isEqualTo("ops-1");
    }

    @Test
    void mojibakeIsRestoredToChinese() {
        String garbled = asContainerSees("测试员");

        assertThat(garbled).isNotEqualTo("测试员");
        assertThat(HeaderText.decode(garbled)).isEqualTo("测试员");
    }

    @Test
    void mixedChineseAndAsciiIsRestored() {
        assertThat(HeaderText.decode(asContainerSees("运维-张伟"))).isEqualTo("运维-张伟");
    }

    @Test
    void latin1ThatIsNotUtf8IsLeftAlone() {
        // 单个 0xE9 不是合法的 UTF-8 起始字节，不能硬转，否则会变成替换字符
        String latin1 = "caf" + (char) 0xE9;

        assertThat(HeaderText.decode(latin1)).isEqualTo(latin1);
    }

    @Test
    void nullAndEmptyAreSafe() {
        assertThat(HeaderText.decode(null)).isNull();
        assertThat(HeaderText.decode("")).isEmpty();
    }
}
