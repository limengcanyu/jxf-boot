package org.asura.mybatisplus.druid.dynamic.datasource.web;

import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.dynamic.datasource.config.TenantProperties;
import org.asura.mybatisplus.druid.dynamic.datasource.domain.TenantUser;
import org.asura.mybatisplus.druid.dynamic.datasource.exception.UserNotFoundException;
import org.asura.mybatisplus.druid.dynamic.datasource.service.PlatformUserService;
import org.asura.mybatisplus.druid.dynamic.datasource.service.TenantAdminService;
import org.asura.mybatisplus.druid.dynamic.datasource.service.TenantUserService;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.CreateUserCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.RegisterTenantCommand;
import org.asura.mybatisplus.druid.dynamic.datasource.service.dto.TenantSummary;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.TenantRegistry;
import org.asura.mybatisplus.druid.dynamic.datasource.tenant.exception.UnknownTenantException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 三个控制器的 HTTP 契约：状态码、problem+json、字段校验。
 *
 * <p>过滤链关掉（{@code addFilters = false}）：租户解析由 {@code TenantFilterTest} 单独测，
 * 这里只看 Web 层怎么把 service 结果映射成 JSON。
 */
@WebMvcTest(controllers = {TenantUserController.class, TenantAdminController.class, PlatformUserController.class})
@AutoConfigureMockMvc(addFilters = false)
@EnableConfigurationProperties(TenantProperties.class)
class WebApiTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TenantUserService userService;

    @MockitoBean
    private TenantAdminService adminService;

    @MockitoBean
    private PlatformUserService platformUserService;

    @MockitoBean
    private TenantRegistry registry;

    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("GET /api/users 返回当前租户的用户列表")
    void listsTenantUsers() throws Exception {
        when(userService.list()).thenReturn(List.of(new TenantUser(1L, "alice", "爱丽丝", "tenant_a", CREATED_AT)));

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].username").value("alice"))
                .andExpect(jsonPath("$[0].tenantTag").value("tenant_a"));
    }

    @Test
    @DisplayName("GET /api/users/count 返回计数对象")
    void countsTenantUsers() throws Exception {
        when(userService.count()).thenReturn(3L);

        mockMvc.perform(get("/api/users/count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(3));
    }

    @Test
    @DisplayName("GET /api/users/{id} 命中 200，未命中 404 problem+json")
    void getByIdMapsFoundAndMissing() throws Exception {
        when(userService.get(1L)).thenReturn(new TenantUser(1L, "alice", "爱丽丝", "tenant_a", CREATED_AT));
        when(userService.get(9L)).thenThrow(new UserNotFoundException(9L));

        mockMvc.perform(get("/api/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"));

        mockMvc.perform(get("/api/users/9"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("用户不存在：9"));
    }

    @Test
    @DisplayName("POST /api/users 201，命令对象只带请求里的两个字段")
    void createsTenantUser() throws Exception {
        when(userService.create(any(CreateUserCommand.class)))
                .thenReturn(new TenantUser(5L, "dave", "戴夫", "tenant_b", CREATED_AT));

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"dave","displayName":"戴夫"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.tenantTag").value("tenant_b"));

        verify(userService).create(new CreateUserCommand("dave", "戴夫"));
    }

    @Test
    @DisplayName("POST /api/users 字段不合法 400，errors 里带字段名")
    void rejectsInvalidUserPayload() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ab","displayName":""}"""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors[0].field").exists())
                .andExpect(jsonPath("$.title").value("Bad Request"));
    }

    @Test
    @DisplayName("GET /api/platform/users 固定读平台库")
    void listsPlatformUsers() throws Exception {
        when(platformUserService.list())
                .thenReturn(List.of(new TenantUser(1L, "admin", "平台管理员", "platform", CREATED_AT)));

        mockMvc.perform(get("/api/platform/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tenantTag").value("platform"));
    }

    @Test
    @DisplayName("GET /api/tenants 返回每个库的统计与池指标")
    void listsTenants() throws Exception {
        when(adminService.list()).thenReturn(List.of(new TenantSummary("platform", true, true, 2,
                new TenantRegistry.PoolSnapshot(1, 2, 8, 0, 3))));

        mockMvc.perform(get("/api/tenants"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].key").value("platform"))
                .andExpect(jsonPath("$[0].primary").value(true))
                .andExpect(jsonPath("$[0].pool.max").value(8));
    }

    @Test
    @DisplayName("POST /api/tenants 201；key 不符合规则 400")
    void registersTenant() throws Exception {
        when(adminService.register(any(RegisterTenantCommand.class)))
                .thenReturn(new TenantSummary("fresh_co", false, false, 1,
                        new TenantRegistry.PoolSnapshot(0, 1, 8, 0, 1)));

        mockMvc.perform(post("/api/tenants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"key":"fresh_co","displayName":"新公司"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userCount").value(1));

        mockMvc.perform(post("/api/tenants")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"key":"Bad-Key!","displayName":"非法"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(
                        org.hamcrest.Matchers.containsString("租户 key")));
    }

    @Test
    @DisplayName("DELETE /api/tenants/{key} 204；未知租户 404")
    void removesTenant() throws Exception {
        org.mockito.Mockito.doThrow(new UnknownTenantException("ghost")).when(adminService).remove("ghost");

        mockMvc.perform(delete("/api/tenants/fresh_co"))
                .andExpect(status().isNoContent());

        mockMvc.perform(delete("/api/tenants/ghost"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("租户不存在：ghost"));
    }
}
