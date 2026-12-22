package org.asura.caffeine.controller;

import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.UserDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口层契约。
 *
 * <p>重点不是"能返回 200"，而是那些只有走完整个 Spring MVC 链路才出现的分支：
 * 查不到到底是 404 还是空 body + 200、缓存名写错是 500 还是 404、
 * 手动缓存未命中是不是 404。整改前这几种情况分别是"空 body + 200"和"500"。
 */
@SpringBootTest
@AutoConfigureMockMvc
class BizDataControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearCaches() {
        cacheManager.getCache(CaffeineCacheConfig.USER).clear();
    }

    @Test
    @DisplayName("查到用户返回 200 和真实字段")
    void getUserFound() throws Exception {
        mockMvc.perform(get("/api/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(1))
                .andExpect(jsonPath("$.userName").value("张三"));
    }

    @Test
    @DisplayName("查不到用户返回 404 和结构化错误体，不是空 body + 200")
    void getUserNotFound() throws Exception {
        mockMvc.perform(get("/api/users/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("user-not-found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.details").value("用户不存在：9999"));
    }

    @Test
    @DisplayName("商品同理：命中 200、不存在 404")
    void goodsFoundAndNotFound() throws Exception {
        mockMvc.perform(get("/api/goods/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goodsName").value("机械键盘"));

        mockMvc.perform(get("/api/goods/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("goods-not-found"));
    }

    @Test
    @DisplayName("手动写缓存后能读到，清除后读不到")
    void manualCacheRoundTrip() throws Exception {
        mockMvc.perform(put("/api/cache/users/7001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":7001,\"userName\":\"缓存里的人\",\"age\":40,\"phone\":\"13700137000\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/cache/users/7001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userName").value("缓存里的人"));

        mockMvc.perform(delete("/api/cache/users/7001"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/cache/users/7001"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("cache-entry-not-found"));
    }

    @Test
    @DisplayName("清空已配置的缓存空间返回 200 和名字")
    void clearKnownCache() throws Exception {
        mockMvc.perform(delete("/api/cache/" + CaffeineCacheConfig.USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cleared").value(CaffeineCacheConfig.USER));
    }

    @Test
    @DisplayName("清空一个不存在的缓存空间返回 404 和结构化错误，不是 500")
    void clearUnknownCacheIs404() throws Exception {
        mockMvc.perform(delete("/api/cache/noSuchCache"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("cache-not-configured"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.details").value("未配置的缓存空间：noSuchCache"));
    }

    @Test
    @DisplayName("删除用户返回 204，随后查询变 404，缓存条目同时被清掉")
    void deleteUserEvictsCache() throws Exception {
        mockMvc.perform(get("/api/users/1")).andExpect(status().isOk());
        assertThat(cacheManager.getCache(CaffeineCacheConfig.USER).get(1L)).isNotNull();

        mockMvc.perform(delete("/api/users/1"))
                .andExpect(status().isNoContent());

        assertThat(cacheManager.getCache(CaffeineCacheConfig.USER).get(1L))
                .as("@CacheEvict 必须生效，否则读到的仍是被删掉的人").isNull();
        mockMvc.perform(get("/api/users/1"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("@CachePut 路径：更新不存在的用户会新建，之后能查到")
    void updateCreatesUser() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":8001,\"userName\":\"新建用户\",\"age\":22,\"phone\":\"13600136000\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userName").value("新建用户"));

        mockMvc.perform(get("/api/users/8001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userName").value("新建用户"));
    }

    // ---- 以下四条是第三轮语义审计补的：真端口探针能复现，单测必须钉住 ----

    @Test
    @DisplayName("请求体缺 userId 返回 400，不是 500")
    void missingUserIdIs400() throws Exception {
        // 改前：@CachePut 的 SpEL #user.userId 直接 NPE，接口 500，看起来像服务端崩了
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userName\":\"没有ID\",\"age\":30}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid-argument"))
                .andExpect(jsonPath("$.details").value(org.hamcrest.Matchers.containsString("userId")));
    }

    @Test
    @DisplayName("空白名字、负年龄、非法手机号一律 400，且不写进缓存")
    void invalidFieldsAreRejected() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":4,\"userName\":\"  \",\"age\":-5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid-argument"));

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":5,\"userName\":\"年龄越界\",\"age\":200}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":6,\"userName\":\"手机号错\",\"age\":30,\"phone\":\"123\"}"))
                .andExpect(status().isBadRequest());

        // 关键：被拒的请求不能留下缓存条目，否则后面读缓存会拿到脏数据
        assertThat(cacheManager.getCache(CaffeineCacheConfig.USER).get(4L))
                .as("校验失败的用户不能进缓存").isNull();
        mockMvc.perform(get("/api/users/4")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("手动写缓存时路径 userId 与请求体不一致返回 400，不写脏条目")
    void mismatchedManualCacheKeyIs400() throws Exception {
        mockMvc.perform(put("/api/cache/users/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":999,\"userName\":\"冒名\",\"age\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid-argument"))
                .andExpect(jsonPath("$.details").value("路径 userId=1 与请求体 userId=999 不一致"));

        // 改前这条 PUT 会 204，之后 GET /api/cache/users/1 返回 userId=999
        mockMvc.perform(get("/api/cache/users/1"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("坏 JSON、路径变量类型错都是 400，不是 500")
    void malformedRequestsAre400() throws Exception {
        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("malformed-json"));

        mockMvc.perform(get("/api/users/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid-argument"))
                .andExpect(jsonPath("$.details").value("参数 userId 的值无法解析：abc"));
    }

    @Test
    @DisplayName("未知路径 404、方法不支持 405，且都是统一的错误体形状")
    void unknownPathAndMethod() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not-found"))
                .andExpect(jsonPath("$.details").value("路径不存在：/api/nope"));

        mockMvc.perform(post("/api/goods/100"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error").value("method-not-allowed"));
    }
}
