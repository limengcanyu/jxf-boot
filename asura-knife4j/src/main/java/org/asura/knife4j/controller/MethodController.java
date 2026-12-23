package org.asura.knife4j.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.asura.knife4j.dto.ApiResult;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 演示"同一个 URL 挂多个 HTTP method"，这是 OpenAPI 文档最容易渲染错的一类结构。
 *
 * <p>整改前这个类只有一个 {@code @RequestMapping("/allMethod")}（不带 method），
 * 等于所有 HTTP 方法都命中同一个方法，而它要演示的"相同 url 不同 method"根本没有第二个方法，
 * 演示是空的。现在同一个 {@code /api/methods/profile} 上挂了 GET / POST / PUT / DELETE 四个。
 *
 * <p>文档里它应该渲染成一个路径、四个操作；如果只显示一个，说明渲染端按 url 去重了。
 */
@Tag(name = "同 URL 多方法", description = "一个路径四个 method，用于验证文档是否按 method 拆分")
@RestController
@RequestMapping(value = "/api/methods", produces = MediaType.APPLICATION_JSON_VALUE)
public class MethodController {

    @Operation(summary = "查询", description = "GET /api/methods/profile")
    @GetMapping("/profile")
    public ApiResult<String> get() {
        return ApiResult.ok("GET");
    }

    @Operation(summary = "创建", description = "POST /api/methods/profile")
    @PostMapping("/profile")
    public ApiResult<String> post() {
        return ApiResult.ok("POST");
    }

    @Operation(summary = "更新", description = "PUT /api/methods/profile")
    @PutMapping("/profile")
    public ApiResult<String> put() {
        return ApiResult.ok("PUT");
    }

    @Operation(summary = "删除", description = "DELETE /api/methods/profile")
    @DeleteMapping("/profile")
    public ApiResult<String> delete() {
        return ApiResult.ok("DELETE");
    }
}