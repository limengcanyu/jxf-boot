package org.asura.mybatis.plus.audit;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * 请求头文本的编码修复。
 *
 * <p>HTTP 头按规范只允许 ASCII 可见字符，Servlet 容器一律按 ISO-8859-1 解码头值。
 * 客户端若要传中文，只能把 UTF-8 字节塞进头里——于是服务端拿到的是
 * {@code 测试员} 的字节被逐个当成 latin-1 字符的产物（显示为 {@code æµ‹è¯•å‘˜}）。
 *
 * <p>这里做一次可逆还原：把字符串按 ISO-8859-1 取回原始字节，再按 UTF-8 严格解码。
 * 用 {@link CodingErrorAction#REPORT} 而不是默认的替换，是为了让"本来就是 latin-1 的值"
 * 或纯 ASCII 能原样返回，不会被改成一串问号。
 */
final class HeaderText {

    private HeaderText() {
    }

    /**
     * @param value 容器解出来的头值，可为 null
     * @return 还原后的文本；无法按 UTF-8 解释时原样返回
     */
    static String decode(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        byte[] raw = value.getBytes(StandardCharsets.ISO_8859_1);
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException e) {
            return value;
        }
    }
}
