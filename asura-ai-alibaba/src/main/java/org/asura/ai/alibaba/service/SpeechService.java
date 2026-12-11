package org.asura.ai.alibaba.service;

import org.asura.ai.alibaba.dto.request.SpeechToTextRequest;
import org.asura.ai.alibaba.dto.request.TextToSpeechRequest;
import org.asura.ai.alibaba.dto.response.SpeechToTextResponse;
import org.asura.ai.alibaba.dto.response.TextToSpeechResponse;

/**
 * 语音能力。当前未接入语音模型，实现固定抛 501。
 */
public interface SpeechService {

    /**
     * @param request 请求
     * @return 合成结果
     */
    TextToSpeechResponse textToSpeech(TextToSpeechRequest request);

    /**
     * @param request 请求
     * @return 识别结果
     */
    SpeechToTextResponse speechToText(SpeechToTextRequest request);
}
