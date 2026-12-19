package org.asura.ai.alibaba.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.SpeechToTextRequest;
import org.asura.ai.alibaba.dto.request.TextToSpeechRequest;
import org.asura.ai.alibaba.dto.response.SpeechToTextResponse;
import org.asura.ai.alibaba.dto.response.TextToSpeechResponse;
import org.asura.ai.alibaba.exception.BusinessException;
import org.asura.ai.alibaba.service.SpeechService;
import org.springframework.stereotype.Service;

/**
 * 语音能力。
 *
 * <p>原来 TTS 返回 100 个零字节的 Base64 当"音频"，STT 返回一句"需要额外依赖支持"，
 * 两个接口都是 200。假的成功比明确的失败更难查，现在统一 501。
 */
@Slf4j
@Service
public class SpeechServiceImpl implements SpeechService {

    @Override
    public TextToSpeechResponse textToSpeech(TextToSpeechRequest request) {
        log.info("语音合成请求被拒绝: 未接入语音模型, length={}", request.text().length());
        throw BusinessException.notImplemented("语音合成未接入：本模块只演示文本模型与向量检索");
    }

    @Override
    public SpeechToTextResponse speechToText(SpeechToTextRequest request) {
        log.info("语音识别请求被拒绝: 未接入语音模型");
        throw BusinessException.notImplemented("语音识别未接入：本模块只演示文本模型与向量检索");
    }
}
