package org.asura.ai.alibaba.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.ImageRequest;
import org.asura.ai.alibaba.dto.response.ImageResponse;
import org.asura.ai.alibaba.exception.BusinessException;
import org.asura.ai.alibaba.service.ImageService;
import org.springframework.stereotype.Service;

/**
 * 图片生成。
 *
 * <p>原来返回 {@code images: []} 并给 200，调用方会以为生成成功、只是没有图。
 * 现在明确 501：能力没接就是没接。
 */
@Slf4j
@Service
public class ImageServiceImpl implements ImageService {

    @Override
    public ImageResponse generateImage(ImageRequest request) {
        log.info("图片生成请求被拒绝: 未接入图像模型, prompt={}", request.prompt());
        throw BusinessException.notImplemented("图片生成未接入：本模块只演示文本模型与向量检索");
    }
}
