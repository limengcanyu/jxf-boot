package org.asura.ai.alibaba.dto.request;

/**
 * 语音转文本请求。本模块未接入语音模型，接口固定返回 501。
 *
 * @param audioUrl         音频地址
 * @param audioBase64      Base64 音频
 * @param format           格式
 * @param enablePunctuation 是否加标点
 */
public record SpeechToTextRequest(
        String audioUrl,
        String audioBase64,
        String format,
        Boolean enablePunctuation) {

    public SpeechToTextRequest {
        format = (format == null || format.isBlank()) ? "mp3" : format;
        enablePunctuation = enablePunctuation == null ? Boolean.TRUE : enablePunctuation;
    }
}
