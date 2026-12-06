package org.asura.knife4j.controller;

import org.asura.knife4j.common.RestMessage;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "相同URL")
@RequestMapping("/api/methods")
@RestController
public class MethodController {

    @Operation(summary = "相同url,不同method", description = "针对相同url，不同mehtod类型未展示bug")
    @RequestMapping(value = "/allMethod")
    public RestMessage allMethod() {
        RestMessage r = new RestMessage();
        r.setData("针对相同url，不同mehtod类型未展示bug");
        return r;
    }

}
