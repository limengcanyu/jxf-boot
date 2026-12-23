package org.asura.knife4j.controller;

import java.util.List;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.asura.knife4j.dto.ApiResult;
import org.asura.knife4j.dto.PersonRequest;
import org.asura.knife4j.dto.WorkExperience;
import org.asura.knife4j.exception.BusinessException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 演示 {@code @ApiResponses}：一个接口上同时声明成功与多类失败，文档里会渲染成"响应"表。
 *
 * <p>整改前这两个方法各写了一遍完全相同的"阿里妈妈/董事长/2011/2018"假数据，
 * 入参 {@code rr} 收进来直接丢掉，POST 和 PUT 的区别只剩下方法名。
 * 现在两个方法都返回真实入参，PUT 额外演示"校验失败抛业务异常"。
 */
@Tag(name = "响应与校验", description = "统一信封 + @ApiResponses 声明的错误码")
@RestController
@RequestMapping(value = "/api/response", produces = MediaType.APPLICATION_JSON_VALUE)
public class ApiResponseController {

    @Operation(summary = "创建人员", description = "校验通过则回显入参；name 或 tel 为空返回 400")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "创建成功"),
            @ApiResponse(responseCode = "400", description = "参数没填好"),
            @ApiResponse(responseCode = "415", description = "Content-Type 不是 application/json")
    })
    @PostMapping("/person")
    public ApiResult<PersonRequest> create(@Valid @RequestBody PersonRequest request) {
        return ApiResult.ok(withSampleExperience(request));
    }

    @Operation(summary = "更新人员", description = "name 以「非法」开头时抛业务异常，演示 400 的统一出口")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "更新成功"),
            @ApiResponse(responseCode = "400", description = "参数没填好或业务校验失败")
    })
    @PutMapping("/person")
    public ApiResult<PersonRequest> update(@Valid @RequestBody PersonRequest request) {
        if (request.getName().startsWith("非法")) {
            throw BusinessException.badRequest("姓名不能以「非法」开头");
        }
        return ApiResult.ok(withSampleExperience(request));
    }

    /** 入参没有工作经历时补一条示例，让数组模型在响应里也能看到真实结构。 */
    private PersonRequest withSampleExperience(PersonRequest request) {
        if (request.getWorkExperiences().isEmpty()) {
            request.setWorkExperiences(List.of(new WorkExperience("示例公司", "后端开发", "2011-01", "2018-06")));
        }
        return request;
    }
}