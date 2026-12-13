package org.asura.ai.controller;

import org.asura.ai.entity.OperationLog;
import org.asura.ai.entity.Role;
import org.asura.ai.entity.User;
import org.asura.ai.mapper.UserMapper;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.OperationLogService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 后台管理接口的 Web 层切片，关掉过滤链（角色校验在 SecurityConfigTest 里）。
 *
 * <p>这里钉的是主键类型：{@code User.id} 是 String，接口签名若写成 Long，
 * 拿真实 id（uuid 形态）调就 400，拿数字串调则查不到人 —— 两条路都不通。
 */
@WebMvcTest(AdminController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private OperationLogService operationLogService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static User user(String id, String name) {
        User u = new User();
        u.setId(id);
        u.setUsername(name);
        u.setRole(Role.USER);
        return u;
    }

    @Test
    @DisplayName("用户列表直接给 mapper 的结果")
    void listUsers() throws Exception {
        when(userMapper.selectList(any())).thenReturn(List.of(user("u-1", "rock"), user("u-2", "guest")));

        mvc.perform(get("/api/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].username").value("rock"));
    }

    @Test
    @DisplayName("按字符串主键查用户：查得到就 200")
    void getUserByStringId() throws Exception {
        when(userMapper.selectById("u-1")).thenReturn(user("u-1", "rock"));

        mvc.perform(get("/api/admin/users/u-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("u-1"));
    }

    @Test
    @DisplayName("查不到就 404")
    void missingUserIs404() throws Exception {
        when(userMapper.selectById("ghost")).thenReturn(null);

        mvc.perform(get("/api/admin/users/ghost"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("删除存在的人：204 且真删了")
    void deleteExistingUser() throws Exception {
        when(userMapper.selectById("u-1")).thenReturn(user("u-1", "rock"));

        mvc.perform(delete("/api/admin/users/u-1"))
                .andExpect(status().isNoContent());

        verify(userMapper).deleteById("u-1");
    }

    @Test
    @DisplayName("删不存在的人：404 且不动库")
    void deleteMissingUserIs404() throws Exception {
        when(userMapper.selectById("ghost")).thenReturn(null);

        mvc.perform(delete("/api/admin/users/ghost"))
                .andExpect(status().isNotFound());

        verify(userMapper, never()).deleteById(any(java.io.Serializable.class));
    }

    @Test
    @DisplayName("日志分页参数原样传给 service")
    void logsPassPaging() throws Exception {
        when(operationLogService.getAllLogs(2, 5)).thenReturn(List.of(new OperationLog()));

        mvc.perform(get("/api/admin/logs").param("page", "2").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        verify(operationLogService).getAllLogs(2, 5);
    }

    @Test
    @DisplayName("按用户查日志走 userId，不是用户名")
    void logsByUser() throws Exception {
        when(operationLogService.getLogsByUserId("u-1")).thenReturn(List.of());

        mvc.perform(get("/api/admin/logs/user/u-1"))
                .andExpect(status().isOk());

        verify(operationLogService).getLogsByUserId(eq("u-1"));
    }
}