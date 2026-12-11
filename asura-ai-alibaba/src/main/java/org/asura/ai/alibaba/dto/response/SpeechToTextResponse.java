package org.asura.ai.alibaba.dto.response;

import java.util.List;

/**
 * 语音识别响应。
 *
 * @param text     识别文本
 * @param segments 分段信息
 */
public record SpeechToTextResponse(String text, List<Segment> segments) {

    /**
     * @param text      片段文本
     * @param startTime 起始秒
     * @param endTime   结束秒
     */
    public record Segment(String text, Double startTime, Double endTime) {
    }
}
