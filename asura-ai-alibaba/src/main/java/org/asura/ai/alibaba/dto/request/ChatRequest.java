package org.asura.ai.alibaba.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * 对话请求。
 *
 * <p>用 record 而不是 {@code @Data + @Builder}：Boot 4 的 Jackson 3 会用 {@code -parameters}
 * 编译出的全参构造器反序列化，字段初始值全部丢失（原来 {@code model}/{@code temperature}
 * 缺省时进到 controller 是 {@code null}）。record 的紧凑构造器是唯一入口，默认值一定生效。
 *
 * @param message        用户消息
 * @param model          模型名，缺省 {@code qwen-max}
 * @param temperature    采样温度，缺省 0.7
 * @param maxTokens      最大输出 token，缺省 2048
 * @param conversationId 会话 ID，缺省由服务端生成
 */
public record ChatRequest(
        @NotBlank(message = "消息内容不能为空") String message,
        String model,
        @Min(value = 0, message = "temperature 不能小于 0")
        @Max(value = 2, message = "temperature 不能大于 2") Double temperature,
        @Min(value = 1, message = "maxTokens 必须大于 0") Integer maxTokens,
        String conversationId) {

    public static final String DEFAULT_MODEL = "qwen-max";
    public static final double DEFAULT_TEMPERATURE = 0.7;
    public static final int DEFAULT_MAX_TOKENS = 2048;

    public ChatRequest {
        model = (model == null || model.isBlank()) ? DEFAULT_MODEL : model;
        temperature = temperature == null ? DEFAULT_TEMPERATURE : temperature;
        maxTokens = maxTokens == null ? DEFAULT_MAX_TOKENS : maxTokens;
    }
}
