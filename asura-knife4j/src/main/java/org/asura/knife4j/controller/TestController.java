package org.asura.knife4j.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.asura.knife4j.dto.ApiResult;
import org.asura.knife4j.dto.PersonRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 演示五种参数绑定方式在文档里的差异，这是 OpenAPI 生成最容易出错的地方。
 *
 * <p>整改前的问题：{@code @Parameter} 全部写在方法上而不是参数上（文档里参数挂不到具体位置，
 * 显示成一个方法级的孤立参数）；{@code puttest(String code)} 没写 {@code @RequestParam}，
 * 靠隐式绑定也能跑，但文档里没有这个参数；{@code reqbody} / {@code reqbody1} / {@code reqbody2}
 * 三个名字不带任何信息；还有一处 {@code ImmutableMap}（Guava）只为拼一个三键 map。
 */
@Tag(name = "参数绑定", description = "@PathVariable / @RequestParam / @RequestHeader / @RequestBody / @ModelAttribute")
@RestController
@RequestMapping(value = "/api/test", produces = MediaType.APPLICATION_JSON_VALUE)
public class TestController {

    @Operation(summary = "路径参数", description = "GET /api/test/path/{id}，参数位置 path")
    @GetMapping("/path/{id}")
    public ApiResult<Map<String, Object>> path(
            @Parameter(description = "资源 ID", example = "42", in = ParameterIn.PATH)
            @PathVariable Long id) {
        return ApiResult.ok(Map.of("id", id));
    }

    @Operation(summary = "查询参数", description = "GET /api/test/query?keyword=&page=&size=，参数位置 query")
    @GetMapping("/query")
    public ApiResult<Map<String, Object>> query(
            @Parameter(description = "关键词", example = "knife4j") @RequestParam String keyword,
            @Parameter(description = "页码，从 1 开始", example = "1") @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "每页条数", example = "10") @RequestParam(defaultValue = "10") int size) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("keyword", keyword);
        body.put("page", page);
        body.put("size", size);
        return ApiResult.ok(body);
    }

    @Operation(summary = "请求头", description = "GET /api/test/header，参数位置 header")
    @GetMapping("/header")
    public ApiResult<Map<String, Object>> header(
            @Parameter(description = "调用方标识", example = "demo-client", in = ParameterIn.HEADER)
            @RequestHeader("X-Client-Id") String clientId) {
        return ApiResult.ok(Map.of("clientId", clientId));
    }

    @Operation(summary = "JSON 请求体", description = "POST /api/test/body，application/json")
    @PostMapping("/body")
    public ApiResult<PersonRequest> body(@Valid @RequestBody PersonRequest request) {
        return ApiResult.ok(request);
    }

    /**
     * 表单绑定。
     *
     * <p>{@code @ModelAttribute} 不加说明时，springdoc 会把它渲染成一个 {@code in: query} 的单参数
     * {@code request}——调用方照着文档填 {@code ?request=...} 只会拿到 400。这里显式声明成
     * {@code application/x-www-form-urlencoded} 的 requestBody，并把自动生成的参数隐藏掉，
     * 文档里的形状才和真实绑定一致。
     */
    @Operation(summary = "表单绑定", description = "POST /api/test/form，application/x-www-form-urlencoded")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content = @Content(mediaType = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
                    schema = @Schema(implementation = PersonRequest.class)))
    @PostMapping("/form")
    public ApiResult<PersonRequest> form(@Parameter(hidden = true) @Valid @ModelAttribute PersonRequest request) {
        return ApiResult.ok(request);
    }
}