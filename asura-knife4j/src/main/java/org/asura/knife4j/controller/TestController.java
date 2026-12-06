package org.asura.knife4j.controller;

import com.google.common.collect.ImmutableMap;
import org.asura.knife4j.common.ReqEntity;
import org.asura.knife4j.common.RestMessage;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.*;

@Tag(name = "测试用例")
@RestController
@RequestMapping("/api/test")
public class TestController {

    @Operation(summary = "puttest", description = "puttest测试说明2")
    @PutMapping(value = "/puttest")
    @Parameter(name = "code", description = "code")
    public RestMessage puttest(String code) {
        return new RestMessage(code);
    }

    @Operation(summary = "deletetest", description = "deletetest测试说明2")
    @DeleteMapping(value = "/deletetest")
    @Parameter(name = "code", description = "code")
    public RestMessage deletetest(@RequestParam(value = "code") String code) {
        return new RestMessage(code);
    }

    @PostMapping("/reqbody")
    @Operation(summary = "RequestBody接口类型", description = "RequestBody测试接口,实体类型")
    public RestMessage reqbody(@RequestBody ReqEntity reqEntity) {
        return new RestMessage(reqEntity);
    }

    @PostMapping("/reqbody2")
    @Operation(summary = "RequestBody接口类型2", description = "RequestBody测试接口2-string类型")
    public RestMessage reqbody2(@RequestBody String reqEntity) {
        return new RestMessage(reqEntity);
    }

    @PostMapping("/reqbody1")
    @Operation(summary = "ModelAttribute", description = "ModelAttribute类型参数")
    public RestMessage reqbody1(@ModelAttribute ReqEntity reqEntity) {
        return new RestMessage(reqEntity);
    }

    @PostMapping("/reqbody3")
    @Operation(summary = "header参数", description = "header参数")
    @Parameters({
            @Parameter(name = "code", description = "code"),
            @Parameter(name = "headerparam", description = "headerparam"),
            @Parameter(name = "page", description = "page"),
            @Parameter(name = "page1", description = "page1")
    })
    public RestMessage reqbody3(@RequestHeader(value = "headerparam") String headerparam, @RequestParam(value = "code") String code,
                                @RequestParam(value = "page") int page, @RequestParam(value = "page1") Long page1) {
        return new RestMessage(ImmutableMap.of("code", code, "header", headerparam, "page", page, "page1", page1));
    }
}
