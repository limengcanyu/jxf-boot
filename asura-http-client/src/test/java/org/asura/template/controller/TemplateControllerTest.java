package org.asura.template.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * RestTemplate 示例服务端。
 *
 * <p>两个端点必须各自绑死一个 HTTP 方法。原来的 {@code @RequestMapping} 不限方法，
 * {@code DELETE /template/getRequestParam} 也返回 200——只读查询能被任何动词打到，
 * 网关按方法统计、缓存分方法设 TTL 全部失真。这里用 405 把这件事钉住。</p>
 */
class TemplateControllerTest {

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new TemplateController())
            .setMessageConverters(new MappingJackson2HttpMessageConverter())
            .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
            .build();

    @Test
    @DisplayName("GET /getRequestParam：id 回显，租户/公司字段固定")
    void getRequestParamEchoesId() throws Exception {
        mockMvc.perform(get("/template/getRequestParam").param("id", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.tenant_id").value("tenant_000001"))
                .andExpect(jsonPath("$.company_name").value("公司000001"));
    }

    @Test
    @DisplayName("GET /getRequestParam 缺 id 时 400")
    void getRequestParamRequiresId() throws Exception {
        mockMvc.perform(get("/template/getRequestParam")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /getRequestParam 收到 DELETE 是 405，不是 200")
    void getRequestParamRejectsOtherVerbs() throws Exception {
        mockMvc.perform(delete("/template/getRequestParam").param("id", "1"))
                .andExpect(status().isMethodNotAllowed());
    }

    @Test
    @DisplayName("POST /getRequestParamBody：请求体与 id 合并后返回，业务字段原样保留")
    void postRequestBodyMergesIdIntoBody() throws Exception {
        String body = mockMvc.perform(post("/template/getRequestParamBody")
                        .param("id", "300")
                        .contentType("application/json")
                        .content("{\"name\":\"alita\",\"age\":300}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(300))
                .andExpect(jsonPath("$.name").value("alita"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("alita");
    }

    @Test
    @DisplayName("POST /getRequestParamBody 用 GET 请求是 405")
    void postRequestBodyRejectsGet() throws Exception {
        mockMvc.perform(get("/template/getRequestParamBody").param("id", "1"))
                .andExpect(status().isMethodNotAllowed());
    }
}
