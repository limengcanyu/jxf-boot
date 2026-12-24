package org.asura.database.web;

import java.util.List;

import org.asura.database.domain.User;
import org.asura.database.exception.ConflictException;
import org.asura.database.exception.ResourceNotFoundException;
import org.asura.database.service.UserService;
import org.asura.database.service.dto.CreateUserCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 阻塞式 HTTP 契约：三个 profile 共用同一套 Controller，所以这里只测一遍。
 */
@WebMvcTest(controllers = {UserController.class, EngineController.class})
@AutoConfigureMockMvc(addFilters = false)
class UserApiTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    UserService userService;

    @Test
    void listAndCount() throws Exception {
        when(userService.findAll()).thenReturn(List.of(user(1L)));
        when(userService.count()).thenReturn(3L);

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1));
        mockMvc.perform(get("/api/users/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("3"));
    }

    @Test
    void getByIdAndNotFound() throws Exception {
        when(userService.require(1L)).thenReturn(user(1L));
        when(userService.require(9L)).thenThrow(new ResourceNotFoundException("用户不存在：9"));

        mockMvc.perform(get("/api/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("u1@example.com"));
        mockMvc.perform(get("/api/users/9"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("用户不存在：9"));
    }

    @Test
    void createReturns201AndLocation() throws Exception {
        when(userService.create(any())).thenReturn(user(1001L));

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"张三\",\"age\":30,\"email\":\"u1@example.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/users/1001"));
    }

    @Test
    void createRejectsInvalidBodyWithFieldErrors() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"age\":999,\"email\":\"bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.detail").value("请求参数校验失败"))
                .andExpect(jsonPath("$.name").exists())
                .andExpect(jsonPath("$.age").exists())
                .andExpect(jsonPath("$.email").exists());
    }

    @Test
    void duplicateEmailBecomes409() throws Exception {
        when(userService.create(any())).thenThrow(new ConflictException("邮箱已存在：u1@example.com"));

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"张三\",\"age\":30,\"email\":\"u1@example.com\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void updateAndDelete() throws Exception {
        when(userService.update(eq(1L), any())).thenReturn(user(1L));

        mockMvc.perform(put("/api/users/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"李四\",\"age\":31,\"email\":\"u1@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
        mockMvc.perform(delete("/api/users/1"))
                .andExpect(status().isNoContent());

        verify(userService).delete(1L);
    }

    @Test
    void updateMissingRowIs404() throws Exception {
        when(userService.update(eq(9L), any())).thenThrow(new ResourceNotFoundException("用户不存在：9"));

        mockMvc.perform(put("/api/users/9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"李四\",\"age\":31,\"email\":\"u9@example.com\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void engineReportsActiveProfileOrDefault() throws Exception {
        mockMvc.perform(get("/api/engine"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.engine").value("jdbc"))
                .andExpect(jsonPath("$.profiles").isArray());
    }

    @Test
    void unexpectedFailureIsMaskedAs500() throws Exception {
        when(userService.findAll()).thenThrow(new IllegalStateException("连接池耗尽"));

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("服务内部错误"));
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }
}
