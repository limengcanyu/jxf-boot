package org.asura.ai.alibaba.service;

import org.asura.ai.alibaba.dto.request.ImageRequest;
import org.asura.ai.alibaba.dto.response.ImageResponse;

/**
 * 图片生成。当前未接入图像模型，实现固定抛 501。
 */
public interface ImageService {

    /**
     * @param request 请求
     * @return 图片结果
     */
    ImageResponse generateImage(ImageRequest request);
}
