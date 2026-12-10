package org.asura.common.util;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * URL 编码工具。
 *
 * <p>注意这里不是 {@code application/x-www-form-urlencoded} 编码：空格编码成 {@code %20} 而不是 {@code +}。
 * 本方法目前用于拼 URL 片段和 {@code Content-Disposition} 里的文件名，这两个场景下 {@code +} 会被原样
 * 当成文件名的一部分（浏览器下载下来文件名里会多出一个加号），所以必须走百分号形式。</p>
 */
public final class HttpUtils {

    private HttpUtils() {
    }

    /**
     * 按 UTF-8 对参数做百分号编码。
     *
     * @param value 待编码的参数，不允许为 {@code null}
     * @return 编码后的字符串
     */
    public static String encodeUtf8(String value) {
        Objects.requireNonNull(value, "value");
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

}