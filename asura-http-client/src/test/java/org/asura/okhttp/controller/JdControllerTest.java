package org.asura.okhttp.controller;

import org.asura.okhttp.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * OkHttp 示例的服务端：五种请求形态。
 *
 * <p>这个 controller 的注释里记着三个已修缺陷（随机数上界、多余 ObjectMapper、SuppressWarnings），
 * 其中随机数那条光看代码看不出来，必须靠"多跑几次取值落在集合内"钉住。
 */
class JdControllerTest {

    private final JdController controller = new JdController();
    // 默认的 StringHttpMessageConverter 用 ISO-8859-1 写响应，中文会变 "??"，
    // 这里显式换成 UTF-8，模拟线上 Spring Boot 的默认行为（Boot 强制 UTF-8）
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                    .setMessageConverters(
                            new org.springframework.http.converter.StringHttpMessageConverter(StandardCharsets.UTF_8),
                            new JacksonJsonHttpMessageConverter())
                    .build();

    @Test
    @DisplayName("GET 查询参数：name 原样回显，年龄 0-99，性别与座右铭都取自候选集")
    void getOneFillsRandomFieldsWithinRange() throws Exception {
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(get("/okhttp/get/test").param("name", "张三"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("张三"))
                    .andExpect(jsonPath("$.age").value(org.hamcrest.Matchers.lessThan(100)))
                    .andExpect(jsonPath("$.gender").value(org.hamcrest.Matchers.in(Arrays.asList("男", "女"))))
                    .andExpect(jsonPath("$.motto").isNotEmpty());
        }
    }

    @Test
    @DisplayName("GET 缺 name 时 400（required 生效，不是 500）")
    void getOneRequiresName() throws Exception {
        mockMvc.perform(get("/okhttp/get/test")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST JSON 请求体：返回对象 toString")
    void postOneEchoesBody() throws Exception {
        String body = mockMvc.perform(post("/okhttp/post/test/one")
                        .contentType("application/json")
                        .characterEncoding(StandardCharsets.UTF_8)
                        .content("{\"name\":\"李四\",\"age\":18}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("李四");
    }

    @Test
    @DisplayName("POST 表单：platform 必填且排在最前，name/subject 可缺省")
    void postTwoJoinsFormFields() throws Exception {
        String onlyPlatform = mockMvc.perform(post("/okhttp/post/test/two").characterEncoding(StandardCharsets.UTF_8).param("platform", "京东"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(onlyPlatform).isEqualTo("京东 ^_^ null ^_^ null");

        String full = mockMvc.perform(post("/okhttp/post/test/two").characterEncoding(StandardCharsets.UTF_8)
                        .param("platform", "京东").param("name", "王五").param("subject", "手机"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(full).isEqualTo("京东 ^_^ 王五 ^_^ 手机");
    }

    @Test
    @DisplayName("POST 表单缺 platform 时 400")
    void postTwoRequiresPlatform() throws Exception {
        mockMvc.perform(post("/okhttp/post/test/two")).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST 裸文本流：按 UTF-8 原样回显（直接调方法，standalone 不解析 InputStream 参数）")
    void postThreeEchoesRawText() throws Exception {
        String body = "中文 body\n第二行";
        String result = controller.postThree(
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));

        assertThat(result).isEqualTo(body);
    }

    @Test
    @DisplayName("POST 裸文本流超过 1 MiB：413，不能把截断内容当正常结果返回")
    void postThreeRejectsOversizedBody() {
        byte[] oversized = new byte[JdController.MAX_RAW_BODY_BYTES + 1];
        Arrays.fill(oversized, (byte) 'a');

        org.springframework.web.server.ResponseStatusException e = org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.postThree(new ByteArrayInputStream(oversized)));

        assertThat(e.getStatusCode().value()).isEqualTo(413);
    }

    @Test
    @DisplayName("POST 裸文本流刚好 1 MiB：放行（边界值不能误杀）")
    void postThreeAcceptsBodyAtLimit() throws Exception {
        byte[] atLimit = new byte[JdController.MAX_RAW_BODY_BYTES];
        Arrays.fill(atLimit, (byte) 'a');

        assertThat(controller.postThree(new ByteArrayInputStream(atLimit)))
                .hasSize(JdController.MAX_RAW_BODY_BYTES);
    }

    @Test
    @DisplayName("POST 多文件：每个文件的元信息各占一段")
    void postFourDescribesEachFile() throws Exception {
        MockMultipartFile a = new MockMultipartFile("fileName", "a.txt", "text/plain", "abc".getBytes());
        MockMultipartFile b = new MockMultipartFile("fileName", "b.png", "image/png", new byte[]{1, 2});

        String body = mockMvc.perform(multipart("/okhttp/post/test/four").file(a).file(b))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("a.txt", "b.png", "3B", "2B");
    }

    @Test
    @DisplayName("多文件为空数组时返回空串而不是 NPE")
    void postFourHandlesEmptyArray() {
        assertThat(controller.postFour(new MockMultipartFile[0])).isEmpty();
    }
}