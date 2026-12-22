package org.asura.restful.controller;

import org.asura.restful.dto.request.UserCreateRequest;
import org.asura.restful.dto.request.UserUpdateRequest;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户接口（MockMvc）。
 *
 * <p>整改前这个类用 {@code @TestMethodOrder(OrderAnnotation.class)} + {@code static String createdUserId}
 * 串起来：单跑第 2 条会 404，改任意一条都可能连带后面几条失败，而且第 6 条把
 * "删除后 body.code=204、HTTP 200"这个自相矛盾的行为写进了断言。
 *
 * <p>现在每条用例自己在 {@code @BeforeEach} 建一个独享用户，用完即删，
 * 彼此不共享任何状态，顺序随意、单跑可跑。
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    /** 每条用例自己的用户，避免用户名/邮箱唯一约束在用例间互相踩 */
    private String userId;
    private String username;
    private String email;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        username = "user" + suffix;
        email = suffix + "@example.com";

        MvcResult result = mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserCreateRequest.builder()
                                .username(username)
                                .email(email)
                                .phone("13800138000")
                                .password("password123")
                                .nickname("测试用户")
                                .build())))
                .andExpect(status().isCreated())
                .andReturn();

        userId = objectMapper.readTree(result.getResponse().getContentAsString())
                .get("data").get("id").asText();
    }

    @Test
    @DisplayName("创建用户：返回 201，响应体不含密码")
    void createUser() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String body = objectMapper.writeValueAsString(UserCreateRequest.builder()
                .username("new" + suffix)
                .email("new" + suffix + "@example.com")
                .password("password123")
                .build());

        mockMvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(201))
                .andExpect(jsonPath("$.data.username").value("new" + suffix))
                .andExpect(jsonPath("$.data.nickname").value("new" + suffix))
                .andExpect(jsonPath("$.data.status").value(1))
                // 密码进了实体但不该出接口
                .andExpect(jsonPath("$.data.password").doesNotExist())
                .andExpect(jsonPath("$.data.createdAt").isString());
    }

    @Test
    @DisplayName("创建用户：用户名重复返回 400")
    void createUserWithDuplicateUsername() throws Exception {
        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserCreateRequest.builder()
                                .username(username)
                                .email("other" + UUID.randomUUID() + "@example.com")
                                .password("password123")
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("用户名已存在"));
    }

    @Test
    @DisplayName("创建用户：邮箱重复返回 400")
    void createUserWithDuplicateEmail() throws Exception {
        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserCreateRequest.builder()
                                .username("u" + UUID.randomUUID().toString().substring(0, 8))
                                .email(email)
                                .password("password123")
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("邮箱已被注册"));
    }

    @Test
    @DisplayName("创建用户：用户名过短与其他字段缺失一起返回字段级错误")
    void createUserWithInvalidFields() throws Exception {
        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ab\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.username").value("用户名长度必须在3-50之间"))
                .andExpect(jsonPath("$.data.email").exists())
                .andExpect(jsonPath("$.data.password").exists());
    }

    @Test
    @DisplayName("查询单个用户")
    void getUserById() throws Exception {
        mockMvc.perform(get("/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userId))
                .andExpect(jsonPath("$.data.username").value(username));
    }

    @Test
    @DisplayName("查询不存在的用户返回 404")
    void getUserByIdNotFound() throws Exception {
        mockMvc.perform(get("/users/{id}", "not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("用户不存在"));
    }

    @Test
    @DisplayName("分页：页码超出范围返回空列表而非 500")
    void listUsersWithPageOutOfRange() throws Exception {
        // 整改前这里实测是 500 + IllegalArgumentException: fromIndex(9980) > toIndex(0)
        mockMvc.perform(get("/users").param("page", "999").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.data").isEmpty())
                .andExpect(jsonPath("$.data.page").value(999));
    }

    @Test
    @DisplayName("更新用户：昵称与状态")
    void updateUser() throws Exception {
        mockMvc.perform(put("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserUpdateRequest.builder()
                                .nickname("更新后的昵称")
                                .status(0)
                                .build())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("更新后的昵称"))
                .andExpect(jsonPath("$.data.status").value(0));
    }

    @Test
    @DisplayName("更新用户：用户名改成 1 个字符被拒（原来能改）")
    void updateUserWithTooShortUsername() throws Exception {
        mockMvc.perform(put("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.username").value("用户名长度必须在3-50之间"));
    }

    @Test
    @DisplayName("更新用户：用户名改成三个空格被拒（@Size(min=3) 对空白串是合法的）")
    void updateUserWithBlankUsername() throws Exception {
        mockMvc.perform(put("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.username").value("用户名不能全是空白字符"));
    }

    @Test
    @DisplayName("更新用户：邮箱改成空串被拒（@Email 对空串返回 true，原来能清空）")
    void updateUserWithEmptyEmail() throws Exception {
        mockMvc.perform(put("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.email").value("邮箱不能为空"));
    }

    @Test
    @DisplayName("更新用户：只传昵称时用户名/邮箱为 null，不受新增约束影响")
    void updateUserWithoutUsernameOrEmailPassesValidation() throws Exception {
        mockMvc.perform(put("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"只改昵称\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").value("只改昵称"));
    }

    @Test
    @DisplayName("更新用户：状态只能是 0 或 1（原来能写 99）")
    void updateUserWithInvalidStatus() throws Exception {
        mockMvc.perform(put("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":99}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.status").value("状态只能是 0 或 1"));
    }

    @Test
    @DisplayName("删除用户：HTTP 200 且响应体 code 与状态码一致")
    void deleteUser() throws Exception {
        // 整改前：HTTP 200 但 body 里 code=204，两个状态码互相矛盾
        mockMvc.perform(delete("/users/{id}", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    @DisplayName("删除不存在的用户返回 404")
    void deleteUserNotFound() throws Exception {
        mockMvc.perform(delete("/users/{id}", "not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
    }

    @Test
    @DisplayName("同邮箱换大小写注册被拒：Alice@Example.com 与 alice@example.com 是同一个邮箱")
    void createUserWithDuplicateEmailIgnoringCase() throws Exception {
        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(UserCreateRequest.builder()
                                .username("case1")
                                .email(email.toUpperCase())
                                .password("password123")
                                .build())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("邮箱已被注册"));
    }
}
