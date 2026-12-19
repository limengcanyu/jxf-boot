package org.asura.ai.alibaba.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.ai.alibaba.dto.request.ImageRequest;
import org.asura.ai.alibaba.dto.request.SpeechToTextRequest;
import org.asura.ai.alibaba.dto.request.TextToSpeechRequest;
import org.asura.ai.alibaba.dto.response.ImageResponse;
import org.asura.ai.alibaba.dto.response.SpeechToTextResponse;
import org.asura.ai.alibaba.dto.response.TextToSpeechResponse;
import org.asura.ai.alibaba.exception.BusinessException;
import org.asura.ai.alibaba.service.ImageService;
import org.asura.ai.alibaba.service.SpeechService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 未接入能力的三个入口：图片生成、语音合成、语音识别。
 *
 * <p>这三个 controller 只是转发，但"异常要原样透出、不能被吞成 200"必须有人钉住——
 * 原来的实现正是返回空列表 + 200，调用方以为成功只是没图。</p>
 */
class StubCapabilityControllerTest {

    private final ImageService imageService = mock(ImageService.class);
    private final SpeechService speechService = mock(SpeechService.class);

    @Test
    @DisplayName("图片生成：请求原样交给 service，501 透传")
    void imageGenerateDelegates() {
        ImageRequest request = new ImageRequest("一只猫", null, null, null);
        when(imageService.generateImage(any(ImageRequest.class)))
                .thenThrow(BusinessException.notImplemented("图片生成未接入"));

        assertThatThrownBy(() -> new ImageController(imageService).generate(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未接入");

        // 顺带钉住默认值：紧凑构造器会补齐风格、分辨率、张数
        verify(imageService).generateImage(request);
        org.assertj.core.api.Assertions.assertThat(request.style()).isEqualTo("写实风格");
        org.assertj.core.api.Assertions.assertThat(request.resolution()).isEqualTo("1024x1024");
        org.assertj.core.api.Assertions.assertThat(request.n()).isEqualTo(1);
    }

    @Test
    @DisplayName("语音合成：501 透传，不返回假的 Base64 音频")
    void textToSpeechDelegates() {
        when(speechService.textToSpeech(any(TextToSpeechRequest.class)))
                .thenThrow(BusinessException.notImplemented("语音合成未接入"));

        assertThatThrownBy(() -> new SpeechController(speechService).textToSpeech(new TextToSpeechRequest("你好", null, null, null, null)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> org.assertj.core.api.Assertions
                        .assertThat(((BusinessException) ex).getCode()).isEqualTo(501));
    }

    @Test
    @DisplayName("语音识别：501 透传")
    void speechToTextDelegates() {
        when(speechService.speechToText(any(SpeechToTextRequest.class)))
                .thenThrow(BusinessException.notImplemented("语音识别未接入"));

        assertThatThrownBy(() -> new SpeechController(speechService).speechToText(new SpeechToTextRequest(null, null, null, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("语音识别");
    }

    @Test
    @DisplayName("图片生成：service 正常返回时原样透出，不被 controller 改写")
    void imageGeneratePassesResponseThrough() {
        ImageRequest request = new ImageRequest("一只猫", "赛博朋克", "512x512", 2);
        ImageResponse expected = new ImageResponse(java.util.List.of("https://example.com/cat.png"), "一只猫", "512x512");
        when(imageService.generateImage(request)).thenReturn(expected);

        ImageResponse actual = new ImageController(imageService).generate(request);

        assertThat(actual).isSameAs(expected);
        assertThat(actual.images()).hasSize(1);
    }

    @Test
    @DisplayName("语音合成：service 正常返回时原样透出")
    void textToSpeechPassesResponseThrough() {
        TextToSpeechRequest request = new TextToSpeechRequest("你好", "Cherry", 1.2, 0.8, "wav");
        TextToSpeechResponse expected = new TextToSpeechResponse("AAAA", "wav", 2, "Cherry");
        when(speechService.textToSpeech(request)).thenReturn(expected);

        assertThat(new SpeechController(speechService).textToSpeech(request)).isSameAs(expected);
    }

    @Test
    @DisplayName("语音识别：service 正常返回时原样透出，分段信息不丢")
    void speechToTextPassesResponseThrough() {
        SpeechToTextRequest request = new SpeechToTextRequest("https://example.com/a.mp3", null, "mp3", Boolean.TRUE);
        SpeechToTextResponse expected = new SpeechToTextResponse("你好",
                java.util.List.of(new SpeechToTextResponse.Segment("你好", 0.0, 1.5)));
        when(speechService.speechToText(request)).thenReturn(expected);

        SpeechToTextResponse actual = new SpeechController(speechService).speechToText(request);

        assertThat(actual.segments()).hasSize(1);
    }
}
