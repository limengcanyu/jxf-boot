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
    @DisplayName("查不到用户返回 404，不是空 body + 200")
    void getUserNotFound() throws Exception {
        mockMvc.perform(get("/api/users/9999"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("商品同理：命中 200、不存在 404")
    void goodsFoundAndNotFound() throws Exception {
        mockMvc.perform(get("/api/goods/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goodsName").value("机械键盘"));

        mockMvc.perform(get("/api/goods/9999"))
                .andExpect(status().isNotFound());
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
                .andExpect(status().isNotFound());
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
                .andExpect(jsonPath("$.cache").value("noSuchCache"));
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
}