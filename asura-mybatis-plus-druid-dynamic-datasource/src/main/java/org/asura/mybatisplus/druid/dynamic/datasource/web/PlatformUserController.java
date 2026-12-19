package org.asura.mybatisplus.druid.dynamic.datasource.web;

import org.asura.mybatisplus.druid.dynamic.datasource.service.PlatformUserService;
import org.asura.mybatisplus.druid.dynamic.datasource.web.dto.UserResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 演示 {@code @DS} 注解优先级：即使请求头是 tenant_a，这里也读平台库。
 */
@RestController
@RequestMapping("/api/platform/users")
public class PlatformUserController {

    private final PlatformUserService platformUserService;

    public PlatformUserController(PlatformUserService platformUserService) {
        this.platformUserService = platformUserService;
    }

    @GetMapping
    public List<UserResponse> list() {
        return platformUserService.list().stream().map(UserResponse::from).toList();
    }
}
