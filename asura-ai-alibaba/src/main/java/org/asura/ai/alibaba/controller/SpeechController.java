package org.asura.ai.alibaba.controller;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.SpeechToTextRequest;
import org.asura.ai.alibaba.dto.request.TextToSpeechRequest;
import org.asura.ai.alibaba.dto.response.SpeechToTextResponse;
import org.asura.ai.alibaba.dto.response.TextToSpeechResponse;
import org.asura.ai.alibaba.service.SpeechService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 语音接口。当前固定返回 501，见 {@code SpeechServiceImpl}。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/speech")
public class SpeechController {

    private final SpeechService speechService;

    public SpeechController(SpeechService speechService) {
        this.speechService = speechService;
    }

    /**
     * @param request 请求
     * @return 音频
     */
    @PostMapping("/tts")
    public TextToSpeechResponse textToSpeech(@Valid @RequestBody TextToSpeechRequest request) {
        return speechService.textToSpeech(request);
    }

    /**
     * @param request 请求
     * @return 文本
     */
    @PostMapping("/stt")
    public SpeechToTextResponse speechToText(@Valid @RequestBody SpeechToTextRequest request) {
        return speechService.speechToText(request);
    }
}
