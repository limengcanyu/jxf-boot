package org.asura.ai.alibaba.dto.response;

/**
 * 语音合成响应。
 *
 * @param audioBase64 Base64 音频
 * @param format      格式
 * @param duration    时长（秒）
 * @param voice       音色
 */
public record TextToSpeechResponse(String audioBase64, String format, Integer duration, String voice) {
}
