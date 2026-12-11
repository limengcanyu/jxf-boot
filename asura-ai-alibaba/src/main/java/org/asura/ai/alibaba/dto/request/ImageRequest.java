package org.asura.ai.alibaba.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * 图片生成请求。本模块未接入图像模型，接口固定返回 501，请求体保留用于说明参数形态。
 *
 * @param prompt     提示词
 * @param style      风格
 * @param resolution 分辨率
 * @param n          生成张数
 */
public record ImageRequest(
        @NotBlank(message = "图片描述不能为空") String prompt,
        String style,
        String resolution,
        @Min(value = 1, message = "n 至少为 1")
        @Max(value = 4, message = "n 最多为 4") Integer n) {

    public ImageRequest {
        style = (style == null || style.isBlank()) ? "写实风格" : style;
        resolution = (resolution == null || resolution.isBlank()) ? "1024x1024" : resolution;
        n = n == null ? 1 : n;
    }
}
