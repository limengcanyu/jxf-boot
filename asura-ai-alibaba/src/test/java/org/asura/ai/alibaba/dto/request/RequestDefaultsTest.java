package org.asura.ai.alibaba.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 请求 DTO 的默认值与校验。
 *
 * <p>这两个记录的紧凑构造器是本模块"默认值一定生效"的唯一保证：改成
 * {@code @Data + @Builder} 之后 Jackson 3 会用全参构造器反序列化，字段初始值全丢，
 * 于是 {@code model}/{@code temperature} 到 controller 就是 {@code null}。</p>
 */
class RequestDefaultsTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private static List<String> messages(Object target, Validator validator) {
        return validator.validate(target).stream().map(v -> v.getMessage()).sorted().toList();
    }

    @Test
    @DisplayName("ChatRequest：model/temperature/maxTokens 缺省时补默认值，显式空串也算缺省")
    void chatRequestDefaults() {
        ChatRequest request = new ChatRequest("你好", null, null, null, null);

        assertThat(request.model()).isEqualTo(ChatRequest.DEFAULT_MODEL);
        assertThat(request.temperature()).isEqualTo(ChatRequest.DEFAULT_TEMPERATURE);
        assertThat(request.maxTokens()).isEqualTo(ChatRequest.DEFAULT_MAX_TOKENS);
        assertThat(request.conversationId()).isNull();

        assertThat(new ChatRequest("你好", "  ", 0.2, 16, "c1").model())
                .isEqualTo(ChatRequest.DEFAULT_MODEL);
    }

    @Test
    @DisplayName("ChatRequest：空消息、温度越界、maxTokens 为 0 都要被拦下")
    void chatRequestValidation() {
        assertThat(messages(new ChatRequest("  ", null, null, null, null), validator))
                .containsExactly("消息内容不能为空");
        assertThat(messages(new ChatRequest("你好", null, 3.0, null, null), validator))
                .containsExactly("temperature 不能大于 2");
        assertThat(messages(new ChatRequest("你好", null, -0.1, null, null), validator))
                .containsExactly("temperature 不能小于 0");
        assertThat(messages(new ChatRequest("你好", null, null, 0, null), validator))
                .containsExactly("maxTokens 必须大于 0");
    }

    @Test
    @DisplayName("EmbeddingRequest：model 缺省为 local-hash-256，texts 不能为空")
    void embeddingRequestDefaults() {
        assertThat(new EmbeddingRequest(List.of("a"), null).model()).isEqualTo(EmbeddingRequest.DEFAULT_MODEL);
        assertThat(new EmbeddingRequest(List.of("a"), "").model()).isEqualTo(EmbeddingRequest.DEFAULT_MODEL);
        assertThat(messages(new EmbeddingRequest(List.of(), "x"), validator)).containsExactly("文本列表不能为空");
    }

    @Test
    @DisplayName("StoreEmbeddingsRequest：namespace 缺省 default，并真的参与 key 前缀")
    void storeEmbeddingsRequestDefaults() {
        assertThat(new StoreEmbeddingsRequest(List.of("a"), null).namespace())
                .isEqualTo(StoreEmbeddingsRequest.DEFAULT_NAMESPACE);
        assertThat(new StoreEmbeddingsRequest(List.of("a"), "  ").namespace())
                .isEqualTo(StoreEmbeddingsRequest.DEFAULT_NAMESPACE);
        assertThat(messages(new StoreEmbeddingsRequest(null, "ns"), validator)).containsExactly("文本列表不能为空");
    }

    @Test
    @DisplayName("ImageRequest：风格/分辨率/张数都有缺省值，n 越界被拦下")
    void imageRequestDefaults() {
        ImageRequest request = new ImageRequest("一只猫", null, null, null);

        assertThat(request.style()).isEqualTo("写实风格");
        assertThat(request.resolution()).isEqualTo("1024x1024");
        assertThat(request.n()).isEqualTo(1);
        assertThat(new ImageRequest("猫", "   ", "", null).style()).isEqualTo("写实风格");
        assertThat(messages(new ImageRequest("猫", null, null, 5), validator)).containsExactly("n 最多为 4");
        assertThat(messages(new ImageRequest(" ", null, null, null), validator)).containsExactly("图片描述不能为空");
    }

    @Test
    @DisplayName("TextToSpeechRequest：音色/语速/音量/格式都有缺省值，空文本被拦下")
    void textToSpeechRequestDefaults() {
        TextToSpeechRequest request = new TextToSpeechRequest("你好", null, null, null, null);

        assertThat(request.voice()).isEqualTo("Aiyue");
        assertThat(request.rate()).isEqualTo(1.0);
        assertThat(request.volume()).isEqualTo(1.0);
        assertThat(request.format()).isEqualTo("mp3");
        assertThat(new TextToSpeechRequest("你好", "  ", null, null, "  ").voice()).isEqualTo("Aiyue");
        assertThat(messages(new TextToSpeechRequest("  ", null, null, null, null), validator))
                .containsExactly("文本内容不能为空");
    }

    @Test
    @DisplayName("SpeechToTextRequest：格式缺省 mp3，标点缺省开启")
    void speechToTextRequestDefaults() {
        SpeechToTextRequest request = new SpeechToTextRequest(null, null, null, null);

        assertThat(request.format()).isEqualTo("mp3");
        assertThat(request.enablePunctuation()).isTrue();
        assertThat(new SpeechToTextRequest(null, null, "  ", Boolean.FALSE).format()).isEqualTo("mp3");
        assertThat(new SpeechToTextRequest(null, null, "wav", Boolean.FALSE).enablePunctuation()).isFalse();
    }

    @Test
    @DisplayName("显式传入的值原样保留，不会被默认值覆盖")
    void explicitValuesAreKept() {
        TextToSpeechRequest speech = new TextToSpeechRequest("你好", "Cherry", 1.5, 0.6, "wav");
        assertThat(speech.voice()).isEqualTo("Cherry");
        assertThat(speech.rate()).isEqualTo(1.5);
        assertThat(speech.volume()).isEqualTo(0.6);
        assertThat(speech.format()).isEqualTo("wav");

        ImageRequest image = new ImageRequest("一只猫", "水墨画", "2048x2048", 3);
        assertThat(image.style()).isEqualTo("水墨画");
        assertThat(image.resolution()).isEqualTo("2048x2048");
        assertThat(image.n()).isEqualTo(3);
    }
}
