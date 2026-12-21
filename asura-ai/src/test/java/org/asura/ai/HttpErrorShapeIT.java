package org.asura.ai;

import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层的错误出口：状态码与响应体一起断言。
 *
 * <p>为什么要这一层：{@code GlobalExceptionHandlerTest} 直接 new 处理器调方法，
 * 它证明不了"框架抛的异常会不会被这个处理器接住"。{@code HttpMediaTypeNotSupportedException}
 * 继承 {@code ServletException}，只留 {@code Exception} 兜底时它会被吞成 500——
 * 单测里 {@code handler.handleException(...)} 当然是 500，看起来"没毛病"，
 * 只有把请求真发到 DispatcherServlet 才看得见 415 该出而没出。</p>
 *
 * <p>这里用完整上下文 + MockMvc（过滤链也在），所以 401 那条走的是真正的
 * {@code JwtAuthenticationFilter} 与入口点，不是单测里的模拟。</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class HttpErrorShapeIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Content-Type 不对：415，而不是 500「系统内部错误」")
    void wrongContentTypeIs415() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hi"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("Content-Type 不支持")))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("text/plain")));
    }

    @Test
    @DisplayName("方法不对：405，并列支持的方法")
    void wrongMethodIs405() throws Exception {
        mockMvc.perform(get("/api/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("请求方法不支持")))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("POST")));
    }

    @Test
    @DisplayName("路径不存在：404，不是 500（带真 token，别被鉴权抢先拦成 401）")
    void unknownPathIs404() throws Exception {
        mockMvc.perform(get("/api/no-such-path").header("Authorization", "Bearer " + registerAndLogin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("资源不存在：/api/no-such-path"));
    }

    @Test
    @DisplayName("按 id 查不到的文档：404 也带 {error,status}，不是空 body 的裸 404")
    void missingDocumentKeepsErrorEnvelope() throws Exception {
        // 改前控制器是 ResponseEntity.notFound().build()：状态码对了，但 body 空、没有 Content-Type，
        // 前端按 {error,status} 解析拿到空串——状态码对、形状错，正是这一层才看得见的东西
        mockMvc.perform(get("/api/documents/no-such-doc").header("Authorization", "Bearer " + registerAndLogin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("文档不存在：no-such-doc"));
    }

    /**
     * 走一遍真注册 + 真登录拿 token。
     *
     * <p>不能用 {@code @WithMockUser}：这套安全配置显式挂了
     * {@code SecurityContextRepository}，{@code SecurityContextHolderFilter} 会用仓库里的空上下文
     * 覆盖测试塞进去的认证对象，结果是 401 而不是 404。真实 token 才是这条链路的走法。</p>
     */
    private String registerAndLogin() throws Exception {
        String username = "probe" + java.util.UUID.randomUUID().toString().substring(0, 8);
        String body = "{\"username\":\"" + username + "\",\"password\":\"probe12345\",\"email\":\""
                + username + "@example.com\"}";

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        String loginBody = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String token = loginBody.replaceAll("(?s).*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
        org.assertj.core.api.Assertions.assertThat(token)
                .as("登录响应里应该有 token，实际：%s", loginBody)
                .isNotBlank()
                .isNotEqualTo(loginBody);
        return token;
    }

    @Test
    @DisplayName("没带 token：401，且文案是「请先登录」而不是框架默认页")
    void missingTokenIs401() throws Exception {
        mockMvc.perform(get("/api/documents"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("请先登录"));
    }
}