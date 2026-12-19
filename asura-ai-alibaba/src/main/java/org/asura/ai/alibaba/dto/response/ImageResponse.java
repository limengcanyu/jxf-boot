package org.asura.ai.alibaba.dto.response;

import java.util.List;

/**
 * 图片生成响应。未接入图像模型时接口返回 501，本类型只用于说明成功时的形态。
 *
 * @param images     图片地址或 Base64
 * @param prompt     提示词
 * @param resolution 分辨率
 */
public record ImageResponse(List<String> images, String prompt, String resolution) {
}
