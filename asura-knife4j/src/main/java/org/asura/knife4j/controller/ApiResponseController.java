package org.asura.knife4j.controller;

import org.asura.knife4j.common.ReqEntity;
import org.asura.knife4j.common.Rest;
import org.asura.knife4j.common.WorkExperience;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/***
 *
 * @since:swagger-bootstrap-ui-demo 1.0
 * @author <a href="mailto:xiaoymin@foxmail.com">xiaoymin@foxmail.com</a> 
 * 2018/01/20 13:56
 */
@Tag(name = "响应自定义")
@RestController
@RequestMapping("/api/response")
public class ApiResponseController {

    @ApiResponses({@ApiResponse(responseCode = "400", description = "请求参数没填好"),
            @ApiResponse(responseCode = "404", description = "请求路径没有或页面跳转路径不对")
    })
    @PostMapping("/obj")
    public Rest<ReqEntity> obj(ReqEntity rr) {
        ReqEntity reqEntity = new ReqEntity();
        reqEntity.getWorkExperiences().add(new WorkExperience("阿里妈妈", "董事长", "2011", "2018"));
        Rest<ReqEntity> reqEntityRest = new Rest<>();
        reqEntityRest.setData(reqEntity);
        return reqEntityRest;
    }

    @ApiResponses({@ApiResponse(responseCode = "400", description = "请求参数没填好"),
            @ApiResponse(responseCode = "404", description = "请求路径没有或页面跳转路径不对")
    })
    @PutMapping("/obj")
    public Rest<ReqEntity> objPut(ReqEntity rr) {
        ReqEntity reqEntity = new ReqEntity();
        reqEntity.getWorkExperiences().add(new WorkExperience("阿里妈妈", "董事长", "2011", "2018"));
        Rest<ReqEntity> reqEntityRest = new Rest<>();
        reqEntityRest.setData(reqEntity);
        return reqEntityRest;
    }
}

