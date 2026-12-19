package org.asura.ai.alibaba.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 未接入能力时的响应形态。
 *
 * <p>这些类型现在只用于说明"接上之后长什么样"，接口本身返回 501。
 * 保留它们的测试是因为序列化字段名一旦被改动，前端按旧契约写好的代码会静默拿不到值。</p>
 */
class ResponseRecordsTest {

    @Test
    @DisplayName("图片响应：图片列表、提示词、分辨率")
    void imageResponse() {
        ImageResponse response = new ImageResponse(List.of("data:image/png;base64,AAA"), "一只猫", "1024x1024");

        assertThat(response.images()).hasSize(1);
        assertThat(response.prompt()).isEqualTo("一只猫");
        assertThat(response.resolution()).isEqualTo("1024x1024");
    }

    @Test
    @DisplayName("语音合成响应：Base64 音频、格式、时长、音色")
    void textToSpeechResponse() {
        TextToSpeechResponse response = new TextToSpeechResponse("QUJD", "mp3", 3, "Aiyue");

        assertThat(response.audioBase64()).isEqualTo("QUJD");
        assertThat(response.format()).isEqualTo("mp3");
        assertThat(response.duration()).isEqualTo(3);
        assertThat(response.voice()).isEqualTo("Aiyue");
    }

    @Test
    @DisplayName("语音识别响应：全文 + 分段（分段带起止秒）")
    void speechToTextResponse() {
        SpeechToTextResponse response = new SpeechToTextResponse("你好世界",
                List.of(new SpeechToTextResponse.Segment("你好", 0.0, 1.5)));

        assertThat(response.text()).isEqualTo("你好世界");
        assertThat(response.segments()).singleElement()
                .satisfies(segment -> {
                    assertThat(segment.text()).isEqualTo("你好");
                    assertThat(segment.startTime()).isZero();
                    assertThat(segment.endTime()).isEqualTo(1.5);
                });
    }

    @Test
    @DisplayName("检索响应与统一错误体：字段值与 code 一一对应")
    void searchAndCommonResponse() {
        SearchResponse search = new SearchResponse("天气", 5, 1,
                List.of(new SearchResponse.Hit("id-1", "北京今天晴", 0.87)));

        assertThat(search.count()).isEqualTo(1);
        assertThat(search.results()).singleElement()
                .satisfies(hit -> assertThat(hit.score()).isEqualTo(0.87));
        assertThat(CommonResponse.of(400, "参数错").code()).isEqualTo(400);
    }
}