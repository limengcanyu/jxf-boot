package org.asura.knife4j.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口与文档端点的契约测试。
 *
 * <p>重点是 {@code sameUrlIsSplitByHttpMethod}：整改前 {@code /api/methods/allMethod} 只有一个
 * 不带 {@code method} 的 {@code @RequestMapping}，文档里一个路径只有一个操作，
 * 而它要演示的正是"同 url 不同 method"。这条断言如果退化成只检查"路径存在"，问题会重新溜过去。
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiDocsTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("api-docs 可用，且标题来自 OpenApiConfig")
    void apiDocsAvailable() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.info.title").value("asura-knife4j OpenAPI 示例"));
    }

    @Test
    @DisplayName("同一 URL 的四个 method 必须在文档里各占一个操作")
    void sameUrlIsSplitByHttpMethod() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['paths']['/api/methods/profile'].get").exists())
                .andExpect(jsonPath("$['paths']['/api/methods/profile'].post").exists())
                .andExpect(jsonPath("$['paths']['/api/methods/profile'].put").exists())
                .andExpect(jsonPath("$['paths']['/api/methods/profile'].delete").exists());
    }

    @Test
    @DisplayName("参数位置写在参数上：path / query / header 各归各位")
    void parametersCarryLocation() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['paths']['/api/test/path/{id}'].get.parameters[0].in").value("path"))
                .andExpect(jsonPath("$['paths']['/api/test/path/{id}'].get.parameters[0].name").value("id"))
                .andExpect(jsonPath("$['paths']['/api/test/header'].get.parameters[0].in").value("header"))
                .andExpect(jsonPath("$['paths']['/api/test/header'].get.parameters[0].name").value("X-Client-Id"))
                .andExpect(jsonPath("$['paths']['/api/test/query'].get.parameters[0].in").value("query"))
                .andExpect(jsonPath("$['paths']['/api/test/query'].get.parameters[0].required").value(true))
                // page/size 有默认值，文档里必须是 required=false 且带 default
                .andExpect(jsonPath("$['paths']['/api/test/query'].get.parameters[1].required").value(false))
                .andExpect(jsonPath("$['paths']['/api/test/query'].get.parameters[1].schema.default").value(1));
    }

    @Test
    @DisplayName("表单接口在文档里是 urlencoded 请求体，不是一个叫 request 的 query 参数")
    void formDocumentedAsUrlEncodedBody() throws Exception {
        // 不加说明时 springdoc 会把 @ModelAttribute 渲染成 in=query 的单参数 request，
        // 调用方照着填 ?request=... 只会拿到 400——文档形状错了比没文档更糟
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$['paths']['/api/test/form'].post.parameters").doesNotExist())
                .andExpect(jsonPath("$['paths']['/api/test/form'].post.requestBody.required").value(true))
                .andExpect(jsonPath(
                        "$['paths']['/api/test/form'].post.requestBody.content['application/x-www-form-urlencoded'].schema.$ref")
                        .value("#/components/schemas/PersonRequest"));
    }

    @Test
    @DisplayName("swagger-config 指向 api-docs")
    void swaggerConfigAvailable() throws Exception {
        // doc.html 与 webjars 是静态资源，MockMvc 下拿不到（不在 DispatcherServlet 的映射里），
        // 那两条断言放在 AsuraKnife4jIT 里用真容器测
        mockMvc.perform(get("/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/v3/api-docs"));
    }

    @Test
    @DisplayName("四种 method 打到同一个路径，各返回自己的名字")
    void fourMethodsOnSamePath() throws Exception {
        mockMvc.perform(get("/api/methods/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("GET"));
        mockMvc.perform(post("/api/methods/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("POST"));
        mockMvc.perform(put("/api/methods/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("PUT"));
        mockMvc.perform(delete("/api/methods/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("DELETE"));
    }

    @Test
    @DisplayName("路径参数、查询参数、请求头都能绑定")
    void parameterBinding() throws Exception {
        mockMvc.perform(get("/api/test/path/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(42));
        mockMvc.perform(get("/api/test/query").param("keyword", "knife4j"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(10));
        mockMvc.perform(get("/api/test/header").header("X-Client-Id", "demo-client"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientId").value("demo-client"));
    }

    @Test
    @DisplayName("JSON 请求体与表单都能绑定到同一个对象")
    void bodyAndFormBinding() throws Exception {
        String json = """
                {"name":"张三","tel":"13800000000"}""";
        mockMvc.perform(post("/api/test/body").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("张三"));

        mockMvc.perform(post("/api/test/form")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("name", "李四")
                        .param("tel", "13900000000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("李四"));
    }

    @Test
    @DisplayName("缺字段走校验 400，返回统一信封而不是 Boot 默认体")
    void validationReturnsUnifiedBody() throws Exception {
        mockMvc.perform(post("/api/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"张三\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("tel")));
    }

    @Test
    @DisplayName("业务异常按状态码返回，不回 200")
    void businessExceptionCarriesStatus() throws Exception {
        mockMvc.perform(put("/api/response/person")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"非法张三\",\"tel\":\"13800000000\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("姓名不能以「非法」开头"));
    }

    @Test
    @DisplayName("创建成功后回显入参，并补一条示例工作经历")
    void createEchoesRequestBody() throws Exception {
        mockMvc.perform(post("/api/response/person")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"王五\",\"tel\":\"13700000000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("王五"))
                .andExpect(jsonPath("$.data.workExperiences[0].company").value("示例公司"));
    }

    @Test
    @DisplayName("乱路径 404、错误 Content-Type 415、不支持的 method 405")
    void errorBranches() throws Exception {
        mockMvc.perform(get("/api/not-exists"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                // 文案里的路径要带前导斜杠，调用方能直接拿去查
                .andExpect(jsonPath("$.message").value("接口不存在: /api/not-exists"));
        mockMvc.perform(post("/api/test/body").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value(415));
        mockMvc.perform(get("/api/test/body"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(405));
    }

    @Test
    @DisplayName("更新成功也回显入参；自带工作经历时不再补示例（不覆盖用户数据）")
    void updateEchoesRequestBodyWithoutOverridingExperiences() throws Exception {
        String json = """
                {"name":"王五","tel":"13700000000",
                 "workExperiences":[{"company":"某公司","role":"架构师","start":"2020-01","end":"2024-06"}]}""";

        mockMvc.perform(put("/api/response/person").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("王五"))
                .andExpect(jsonPath("$.data.workExperiences.length()").value(1))
                .andExpect(jsonPath("$.data.workExperiences[0].company").value("某公司"))
                .andExpect(jsonPath("$.data.workExperiences[0].role").value("架构师"));
    }

    @Test
    @DisplayName("请求体不是合法 JSON：400 且提示固定文案，不把 Jackson 的栈信息吐给前端")
    void malformedJsonReturnsFixedMessage() throws Exception {
        mockMvc.perform(post("/api/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("请求体格式不正确"));
    }

    @Test
    @DisplayName("报文里 workExperiences 显式写 null：按「没填」处理，200 并补示例经历")
    void nullWorkExperiencesTreatedAsMissing() throws Exception {
        String json = """
                {"name":"a","tel":"b","workExperiences":null}""";

        mockMvc.perform(post("/api/response/person").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workExperiences[0].company").value("示例公司"));

        mockMvc.perform(put("/api/response/person").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.workExperiences[0].company").value("示例公司"));
    }

    @Test
    @DisplayName("参数类型填错是 400，不是 500：?page=abc 与 /path/abc")
    void typeMismatchReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/test/query").param("keyword", "x").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("page")))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("abc")));

        mockMvc.perform(get("/api/test/path/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("id")));
    }

    @Test
    @DisplayName("必填参数没传是 400，不是 500")
    void missingParameterReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/test/query"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("keyword")));
    }
}
