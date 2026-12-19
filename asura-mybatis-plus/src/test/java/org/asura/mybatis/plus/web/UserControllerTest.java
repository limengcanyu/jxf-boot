package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.exception.UserNotFoundException;
import org.asura.mybatis.plus.service.UserService;
import org.asura.mybatis.plus.service.dto.CreateUserCommand;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.asura.mybatis.plus.service.dto.UpdateUserCommand;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户接口的 HTTP 契约。
 * <p>
 * 只切片 MVC 层（service 是 mock）：请求映射、参数校验、状态码与 RFC 9457 错误结构在这里钉住；
 * 真连 MySQL 的行为由 {@code UserCrudIT} 覆盖，两者不重复。
 */
@WebMvcTest(UserController.class)
class UserControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    UserService userService;

    @Test
    void createReturns201AndPassesParsedCommand() throws Exception {
        when(userService.create(any(CreateUserCommand.class))).thenReturn(user(1L, UserStatus.ACTIVE));

        mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"alice","age":28,"email":"alice@example.com"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.statusDescription").value("正常"));

        ArgumentCaptor<CreateUserCommand> captor = ArgumentCaptor.forClass(CreateUserCommand.class);
        verify(userService).create(captor.capture());
        assertThat(captor.getValue()).isEqualTo(new CreateUserCommand("alice", 28, "alice@example.com"));
    }

    @Test
    void invalidBodyReturns400WithFieldErrors() throws Exception {
        mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"m","age":0,"email":"bad"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors.length()").value(3));
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        mvc.perform(post("/api/users").contentType(MediaType.APPLICATION_JSON).content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"));
    }

    @Test
    void getReturnsUserOr404() throws Exception {
        when(userService.require(1L)).thenReturn(user(1L, UserStatus.ACTIVE));
        when(userService.require(404L)).thenThrow(new UserNotFoundException(404L));

        mvc.perform(get("/api/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice@example.com"));

        mvc.perform(get("/api/users/404"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("资源不存在"));
    }

    @Test
    void nonNumericIdReturns400NotServerError() throws Exception {
        mvc.perform(get("/api/users/abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void searchMapsFiltersAndPassesPagingThrough() throws Exception {
        when(userService.search(eq("ali"), eq(UserStatus.ACTIVE), eq(2), eq(5)))
                .thenReturn(new PageResult<>(List.of(user(1L, UserStatus.ACTIVE)), 2, 5, 6));

        mvc.perform(get("/api/users").param("keyword", "ali").param("status", "ACTIVE")
                        .param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].username").value("alice"))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.total").value(6));
    }

    @Test
    void unknownStatusValueReturns400() throws Exception {
        mvc.perform(get("/api/users").param("status", "FROZEN"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void summariesExposeAddressCount() throws Exception {
        when(userService.summaries(eq("ali"), eq(1), eq(20)))
                .thenReturn(new PageResult<>(List.of(new UserRepository.UserSummary(1L, "alice", 28, 2)), 1, 20, 1));

        mvc.perform(get("/api/users/summaries").param("keyword", "ali"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].addressCount").value(2));
    }

    @Test
    void updateReturnsUpdatedUser() throws Exception {
        User updated = user(1L, UserStatus.ACTIVE);
        when(userService.updateProfile(eq(1L), any(UpdateUserCommand.class))).thenReturn(updated);

        mvc.perform(put("/api/users/1").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"age":29,"email":"alice2@example.com"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.age").value(28));
    }

    @Test
    void updateWithInvalidAgeReturns400() throws Exception {
        mvc.perform(put("/api/users/1").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"age":151,"email":"alice@example.com"}"""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void disableAndEnableReturnTheNewStatus() throws Exception {
        when(userService.changeStatus(1L, false)).thenReturn(user(1L, UserStatus.DISABLED));
        when(userService.changeStatus(1L, true)).thenReturn(user(1L, UserStatus.ACTIVE));

        mvc.perform(post("/api/users/1/disable"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"));
        mvc.perform(post("/api/users/1/enable"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void disablingTwiceSurfaces409() throws Exception {
        when(userService.changeStatus(1L, false)).thenThrow(new ConflictException("用户已处于禁用状态：alice"));

        mvc.perform(post("/api/users/1/disable"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("当前状态不允许该操作"));
    }

    @Test
    void deleteReturns204() throws Exception {
        mvc.perform(delete("/api/users/1"))
                .andExpect(status().isNoContent());
        verify(userService).delete(1L);
    }

    @Test
    void unsupportedMethodReturns405() throws Exception {
        mvc.perform(patch("/api/users/1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed());
    }

    private static User user(Long id, UserStatus status) {
        LocalDateTime now = LocalDateTime.of(2024, 5, 1, 10, 0);
        return User.reconstruct(id, "alice", 28, "alice@example.com", status, 0L, now, now);
    }
}