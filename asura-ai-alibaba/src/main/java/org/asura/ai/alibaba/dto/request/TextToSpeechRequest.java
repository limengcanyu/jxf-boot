package org.asura.ai.alibaba.dto.request;

import jakarta.validation.constraints.NotBlank;

/**
 * 文本转语音请求。本模块未接入语音模型，接口固定返回 501。
 *
 * @param text   待合成文本
 * @param voice  音色
 * @param rate   语速
 * @param volume 音量
 * @param format 输出格式
 */
public record TextToSpeechRequest(
        @NotBlank(message = "文本内容不能为空") String text,
        String voice,
        Double rate,
        Double volume,
        String format) {

    public TextToSpeechRequest {
        voice = (voice == null || voice.isBlank()) ? "Aiyue" : voice;
        rate = rate == null ? 1.0 : rate;
        volume = volume == null ? 1.0 : volume;
        format = (format == null || format.isBlank()) ? "mp3" : format;
    }
}
