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

import static org.assertj.core.api.Assertions.assertThat;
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
    @DisplayName("用户列表走 Page 分页：接口 page 从 0 起，Page.current 从 1 起")
    void listUsers() throws Exception {
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<User> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, 10);
        page.setRecords(List.of(user("u-1", "rock"), user("u-2", "guest")));
        when(userMapper.selectPage(any(), any())).thenReturn(page);

        mvc.perform(get("/api/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].username").value("rock"));

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.extension.plugins.pagination.Page<User>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.extension.plugins.pagination.Page.class);
        verify(userMapper).selectPage(captor.capture(), any());
        assertThat(captor.getValue().getCurrent())
                .as("page=0 必须变成 current=1，否则 offset 算出来是负的")
                .isEqualTo(1L);
        assertThat(captor.getValue().getSize()).isEqualTo(10L);
    }

    @Test
    @DisplayName("第二页对应 current=2，不是又一个 current=1")
    void listUsersSecondPage() throws Exception {
        when(userMapper.selectPage(any(), any()))
                .thenReturn(new com.baomidou.mybatisplus.extension.plugins.pagination.Page<User>(2, 10));

        mvc.perform(get("/api/admin/users").param("page", "1").param("size", "10"))
                .andExpect(status().isOk());

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.extension.plugins.pagination.Page<User>> captor =
                org.mockito.ArgumentCaptor.forClass(com.baomidou.mybatisplus.extension.plugins.pagination.Page.class);
        verify(userMapper).selectPage(captor.capture(), any());
        assertThat(captor.getValue().getCurrent()).isEqualTo(2L);
    }

    @Test
    @DisplayName("负数页码给 400，而不是让 MyBatis-Plus 拼出负 offset")
    void listUsersRejectsNegativePage() throws Exception {
        mvc.perform(get("/api/admin/users").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("页码不能为负：page=-1"));

        verify(userMapper, never()).selectPage(any(), any());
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
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("用户不存在：ghost"));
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
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("用户不存在：ghost"));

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
        OperationLog row = new OperationLog();
        row.setId(7L);
        when(operationLogService.getLogsByUserId("u-1")).thenReturn(List.of(row));

        mvc.perform(get("/api/admin/logs/user/u-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7));

        verify(operationLogService).getLogsByUserId(eq("u-1"));
    }
}