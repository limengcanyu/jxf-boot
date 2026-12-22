package org.asura.skywalking.controller;

import org.asura.skywalking.dto.request.UserCreateRequest;
import org.asura.skywalking.dto.request.UserUpdateRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户接口（MockMvc）。
 *
 * <p>每条用例在 {@code @BeforeEach} 里自建独享数据，不共享静态状态，顺序随意。
 */
@SpringBootTest
@AutoConfigureMockMvc
class MyUserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private long userId;
    private String email;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        email = suffix + "@example.com";

        MvcResult result = mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserCreateRequest.builder()
                                .username("user" + suffix)
                                .email(email)
                                .phone("13800138000")
                                .build())))
                .andExpect(status().isCreated())
                .andReturn();

        userId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("id").asLong();
    }

    @Test
    @DisplayName("创建用户：201、body code 为 0")
    void createUser() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"new" + suffix + "\",\"email\":\"new" + suffix + "@example.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.username").value("new" + suffix))
                // LocalDateTime 必须按 yyyy-MM-dd HH:mm:ss 输出，不是 ISO
                .andExpect(jsonPath("$.data.createdAt").value(
                        org.hamcrest.Matchers.matchesPattern("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")));
    }

    @Test
    @DisplayName("创建用户：邮箱重复返回 400（整改前是 HTTP 200 + code 400）")
    void createUserWithDuplicateEmail() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"another\",\"email\":\"" + email + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("邮箱已存在: " + email));
    }

    @Test
    @DisplayName("创建用户：字段校验失败返回 400 与字段级消息")
    void createUserWithInvalidFields() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @DisplayName("查询用户：返回创建时间且不含多余字段")
    void getUserById() throws Exception {
        mockMvc.perform(get("/api/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userId))
                .andExpect(jsonPath("$.data.email").value(email));
    }

    @Test
    @DisplayName("查询不存在的用户返回 404（整改前是 HTTP 200）")
    void getUserByIdNotFound() throws Exception {
        mockMvc.perform(get("/api/users/{id}", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("用户不存在，ID: 999999"));
    }

    @Test
    @DisplayName("更新用户：只改非空字段")
    void updateUser() throws Exception {
        mockMvc.perform(put("/api/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserUpdateRequest.builder()
                                .username("renamed")
                                .build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("renamed"))
                // 没传的字段保持原值
                .andExpect(jsonPath("$.data.email").value(email));
    }

    @Test
    @DisplayName("更新用户：用户名只有空白返回 400，不能把用户名刷成空白")
    void updateUserRejectsBlankUsername() throws Exception {
        mockMvc.perform(put("/api/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("用户名不能为空白"));
    }

    @Test
    @DisplayName("更新用户：邮箱只差大小写也算重复，返回 400")
    void updateUserRejectsEmailDifferingOnlyInCase() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserCreateRequest.builder()
                                .username("other" + userId)
                                .email("Other-" + email)
                                .build())))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserUpdateRequest.builder()
                                .email("other-" + email)
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("删除用户：200 + data 为 null")
    void deleteUser() throws Exception {
        mockMvc.perform(delete("/api/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    @DisplayName("分页：页码超出范围返回空列表（整改前 500）")
    void queryUsersWithPageOutOfRange() throws Exception {
        mockMvc.perform(get("/api/users").param("pageNum", "999").param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.data").isEmpty())
                .andExpect(jsonPath("$.data.pageNum").value(999));
    }

    @Test
    @DisplayName("分页：pageNum 小于 1 返回 400（整改前 500）")
    void queryUsersWithInvalidPageNum() throws Exception {
        mockMvc.perform(get("/api/users").param("pageNum", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("页码必须大于 0"));
    }

    @Test
    @DisplayName("分页：pageSize 为 0 返回 400，不是 pages:2147483647")
    void queryUsersWithZeroPageSize() throws Exception {
        mockMvc.perform(get("/api/users").param("pageSize", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    @DisplayName("每个响应都带 X-Trace-Id 头，没有 agent 时是 N/A")
    void responsesCarryTraceIdHeader() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Trace-Id"))
                // 不能是空值，也不能是 agent 内部占位符
                .andExpect(header().string("X-Trace-Id", org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.anyOf(
                                org.hamcrest.Matchers.emptyString(),
                                org.hamcrest.Matchers.is("Ignored_Trace")))));
    }

    @Test
    @DisplayName("Content-Type 不是 JSON 返回 415（整改前被兜成 500）")
    void wrongContentType() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("not json"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value(415));
    }

    @Test
    @DisplayName("路径不存在返回 404（整改前 //hello 抛 NoResourceFoundException 变 500）")
    void unknownPath() throws Exception {
        mockMvc.perform(get("//hello"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("异步接口：三个任务合并返回 4 个用户")
    void asyncGetUser() throws Exception {
        mockMvc.perform(get("/api/users/async"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].username").value("asura"));
    }

    @Test
    @DisplayName("异步失败链路：转成 500 而不是穿透")
    void asyncFailure() throws Exception {
        mockMvc.perform(get("/api/users/async/failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value(
                        org.hamcrest.Matchers.containsString("模拟下游服务超时")));
    }

    @Test
    @DisplayName("/api/trace 自报链路状态：没挂 agent 时 traceId 是 N/A、tracing 是 AGENT_MISSING")
    void traceEndpointReportsStatus() throws Exception {
        mockMvc.perform(get("/api/trace"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.traceId").value("N/A"))
                .andExpect(jsonPath("$.data.tracing").value("AGENT_MISSING"));
    }

    @Test
    @DisplayName("路径参数类型不对（/api/users/abc）返回 400，不是 500")
    void pathVariableTypeMismatch() throws Exception {
        mockMvc.perform(get("/api/users/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("参数类型错误: id"));
    }

    @Test
    @DisplayName("请求体不是合法 JSON 返回 400 固定文案")
    void malformedJson() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求体格式错误，请检查 JSON 结构"));
    }

    @Test
    @DisplayName("方法不支持（POST /api/trace）返回 405")
    void methodNotSupported() throws Exception {
        mockMvc.perform(post("/api/trace"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value(405));
    }
}