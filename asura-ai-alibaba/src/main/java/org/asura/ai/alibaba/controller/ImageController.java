package org.asura.ai.alibaba.controller;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.ImageRequest;
import org.asura.ai.alibaba.dto.response.ImageResponse;
import org.asura.ai.alibaba.service.ImageService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 图片生成接口。当前固定返回 501，见 {@code ImageServiceImpl}。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/image")
public class ImageController {

    private final ImageService imageService;

    public ImageController(ImageService imageService) {
        this.imageService = imageService;
    }

    /**
     * @param request 请求
     * @return 图片
     */
    @PostMapping("/generate")
    public ImageResponse generate(@Valid @RequestBody ImageRequest request) {
        return imageService.generateImage(request);
    }
}
