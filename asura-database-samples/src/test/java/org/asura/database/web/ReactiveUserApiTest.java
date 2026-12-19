package org.asura.database.web;

import org.asura.database.domain.User;
import org.asura.database.exception.ResourceNotFoundException;
import org.asura.database.service.ReactiveUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 响应式 HTTP 契约。MVC 容器直接把 {@code Mono/Flux} 当返回值，接口语义与阻塞版一致，
 * 只是路径换成 {@code /api/reactive/users}。
 */
@WebMvcTest(controllers = ReactiveUserController.class)
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("r2dbc")
class ReactiveUserApiTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    ReactiveUserService userService;

    @Test
    void listAndCount() throws Exception {
        when(userService.findAll()).thenReturn(Flux.just(user(1L)));
        when(userService.count()).thenReturn(Mono.just(3L));

        exchange(get("/api/reactive/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1));
        exchange(get("/api/reactive/users/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("3"));
    }

    @Test
    void getByIdAndNotFound() throws Exception {
        when(userService.require(1L)).thenReturn(Mono.just(user(1L)));
        when(userService.require(9L)).thenReturn(Mono.error(new ResourceNotFoundException("用户不存在：9")));

        exchange(get("/api/reactive/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("u1@example.com"));
        exchange(get("/api/reactive/users/9"))
                .andExpect(status().isNotFound());
    }

    @Test
    void createReturns201AndLocation() throws Exception {
        when(userService.create(any())).thenReturn(Mono.just(user(1001L)));

        exchange(post("/api/reactive/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"张三\",\"age\":30,\"email\":\"u1@example.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/reactive/users/1001"));
    }

    @Test
    void createRejectsInvalidBody() throws Exception {
        // 校验失败发生在进入 handler 之前，是同步响应，没有 async 派发
        mockMvc.perform(post("/api/reactive/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\",\"age\":999,\"email\":\"bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.name").exists());
    }

    @Test
    void updateAndDelete() throws Exception {
        when(userService.update(eq(1L), any())).thenReturn(Mono.just(user(1L)));
        when(userService.delete(1L)).thenReturn(Mono.empty());

        exchange(put("/api/reactive/users/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"李四\",\"age\":31,\"email\":\"u1@example.com\"}"))
                .andExpect(status().isOk());
        exchange(delete("/api/reactive/users/1"))
                .andExpect(status().isNoContent());
    }

    /**
     * Mono/Flux 返回值会被 MVC 转成异步结果：先确认 asyncStarted，再派发一次拿到最终响应。
     */
    private ResultActions exchange(RequestBuilder builder) throws Exception {
        MvcResult pending = mockMvc.perform(builder).andExpect(request().asyncStarted()).andReturn();
        return mockMvc.perform(asyncDispatch(pending));
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }
}
