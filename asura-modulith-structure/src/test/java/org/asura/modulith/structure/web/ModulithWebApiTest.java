package org.asura.modulith.structure.web;

import org.asura.modulith.structure.inventory.InventoryController;
import org.asura.modulith.structure.inventory.InventoryService;
import org.asura.modulith.structure.inventory.dto.ProductStockView;
import org.asura.modulith.structure.shared.exception.ApiExceptionHandler;
import org.asura.modulith.structure.shared.exception.DuplicateUsernameException;
import org.asura.modulith.structure.shared.exception.ProductNotFoundException;
import org.asura.modulith.structure.shared.exception.UserNotFoundException;
import org.asura.modulith.structure.user.UserController;
import org.asura.modulith.structure.user.UserService;
import org.asura.modulith.structure.user.dto.UserView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户与库存接口的 Web 层切片。
 *
 * <p>这个模块的异常处理器继承 {@code ResponseEntityExceptionHandler}、没有 {@code Exception} 兜底，
 * 正好拿来钉住正确形态：字段校验 400 带 errors 列表、坏 JSON 400 有专门文案、
 * 业务冲突 409、找不到 404，都不会被兜底成 500。
 */
@WebMvcTest({UserController.class, InventoryController.class})
@AutoConfigureMockMvc(addFilters = false)
@Import(ApiExceptionHandler.class)
class ModulithWebApiTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private InventoryService inventoryService;

    @Test
    @DisplayName("注册成功 201，body 是用户视图")
    void registerUser() throws Exception {
        when(userService.register(any())).thenReturn(new UserView(1L, "alice", "Alice"));

        mvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"displayName\":\"Alice\"}"))
                .andExpect(status().isCreated())
                // 201 必须带 Location：客户端据此拿到新资源地址，而不是自己拼路径
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Location", "/api/users/1"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.displayName").value("Alice"));
    }

    @Test
    @DisplayName("用户名含非法字符 → 400，errors 列表里能定位到 username")
    void registerRejectsInvalidUsername() throws Exception {
        mvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"a b\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.errors[0]").value(org.hamcrest.Matchers.startsWith("username: ")));
    }

    @Test
    @DisplayName("重名 → 409，标题是“用户名已存在”")
    void registerRejectsDuplicate() throws Exception {
        when(userService.register(any())).thenThrow(new DuplicateUsernameException("alice"));

        mvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("用户名已存在"));
    }

    @Test
    @DisplayName("请求体不是合法 JSON → 400 且有专门文案，不是 500")
    void registerRejectsBrokenJson() throws Exception {
        mvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{alice"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求体格式错误"));
    }

    @Test
    @DisplayName("查用户：找到返回视图，找不到 404")
    void getUser() throws Exception {
        when(userService.require(1L)).thenReturn(new UserView(1L, "alice", "Alice"));
        mvc.perform(get("/api/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"));

        when(userService.require(2L)).thenThrow(new UserNotFoundException(2L));
        mvc.perform(get("/api/users/2"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("用户不存在"));
    }

    @Test
    @DisplayName("查库存：返回名称与数量，不存在 404")
    void getStock() throws Exception {
        when(inventoryService.require(1L)).thenReturn(new ProductStockView(1L, "机械键盘", 5));
        mvc.perform(get("/api/inventory/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(5));

        when(inventoryService.require(eq(99L))).thenThrow(new ProductNotFoundException(99L));
        mvc.perform(get("/api/inventory/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("商品不存在"));
    }

    @Test
    @DisplayName("路径参数不是数字 → 400（框架默认处理），不会变成 500")
    void nonNumericPathParamIs400() throws Exception {
        mvc.perform(get("/api/users/abc"))
                .andExpect(status().isBadRequest());
        verify(userService, org.mockito.Mockito.never()).require(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    @DisplayName("方法不支持 405、未知路径 404，都由父类处理，不会落成 500")
    void methodNotAllowedAndUnknownPath() throws Exception {
        mvc.perform(put("/api/users"))
                .andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/none"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("框架自带的 4xx 也是中文：路径不存在 404")
    void unknownPathIsChineseProblem() throws Exception {
        mvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("资源不存在：/api/nope"));
    }

    @Test
    @DisplayName("框架自带的 4xx 也是中文：方法不支持 405")
    void unsupportedMethodIsChineseProblem() throws Exception {
        mvc.perform(delete("/api/users/1"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value("请求方法不支持：DELETE"));
    }

    @Test
    @DisplayName("框架自带的 4xx 也是中文：Content-Type 不对 415")
    void unsupportedMediaTypeIsChineseProblem() throws Exception {
        mvc.perform(post("/api/users")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.title").value("Content-Type 不支持"))
                .andExpect(jsonPath("$.detail").value(
                        org.hamcrest.Matchers.startsWith("Content-Type 不支持：")));
    }

    @Test
    @DisplayName("路径参数类型不对是 400「请求参数不合法」，不是英文 Failed to convert")
    void typeMismatchIsChineseProblem() throws Exception {
        mvc.perform(get("/api/users/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("请求参数不合法"))
                .andExpect(jsonPath("$.detail").value("参数 id 的值 [abc] 类型不合法"));
    }
}
