package org.asura.hazelcast.controller;

import org.asura.hazelcast.AsuraHazelcastApplication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口契约。
 *
 * <p>必须显式 {@code classes}：模块里故意有 3 个 {@code @SpringBootApplication}
 * （主类 + A1/A2 两个节点），不指定会报多个 {@code @SpringBootConfiguration}。
 */
@SpringBootTest(classes = AsuraHazelcastApplication.class)
@AutoConfigureMockMvc
class CounterControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("自增两次读到 2，响应里带节点与集群名")
    void incrementTwice() throws Exception {
        mockMvc.perform(delete("/api/counters/demo")).andExpect(status().isOk());

        mockMvc.perform(post("/api/counters/demo/increment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("demo"))
                .andExpect(jsonPath("$.value").value(1))
                .andExpect(jsonPath("$.cluster").value("asura-single"))
                .andExpect(jsonPath("$.member").isNotEmpty());

        mockMvc.perform(post("/api/counters/demo/increment"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(2));

        mockMvc.perform(get("/api/counters/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(2));
    }

    @Test
    @DisplayName("清零后读到 0")
    void resetToZero() throws Exception {
        mockMvc.perform(post("/api/counters/demo/increment")).andExpect(status().isOk());
        mockMvc.perform(delete("/api/counters/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(0));
        mockMvc.perform(get("/api/counters/demo"))
                .andExpect(jsonPath("$.value").value(0));
    }

    @Test
    @DisplayName("未用过的计数器返回 0 而不是 404")
    void unknownCounterReadsZero() throws Exception {
        mockMvc.perform(get("/api/counters/never-used"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(0));
    }

    @Test
    @DisplayName("集群视图：单机配置下 size 为 1")
    void clusterView() throws Exception {
        mockMvc.perform(get("/api/cluster"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cluster").value("asura-single"))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.members[0]").isNotEmpty());
    }

    @Test
    @DisplayName("快照接口列出全部计数器，值是按 key 的当前计数")
    void snapshotListsAllCounters() throws Exception {
        mockMvc.perform(delete("/api/counters/snap-a")).andExpect(status().isOk());
        mockMvc.perform(delete("/api/counters/snap-b")).andExpect(status().isOk());
        mockMvc.perform(post("/api/counters/snap-a/increment")).andExpect(status().isOk());
        mockMvc.perform(post("/api/counters/snap-a/increment")).andExpect(status().isOk());
        mockMvc.perform(post("/api/counters/snap-b/increment")).andExpect(status().isOk());

        // 多节点时这张表里会有别的节点写入的 key，这里只能断言本节点写进去的两条
        mockMvc.perform(get("/api/counters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snap-a").value(2))
                .andExpect(jsonPath("$.snap-b").value(1));
    }

    @Test
    @DisplayName("GET 打到只接受 POST 的自增接口返回 405，不是被同一个方法接住")
    void methodIsDeclared() throws Exception {
        // 整改前 @RequestMapping 不带 method，GET 也会进到同一个方法把计数加一
        mockMvc.perform(get("/api/counters/demo/increment"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("POST")));
    }

    @Test
    @DisplayName("不存在的路径回中文信封，而不是 Spring 的 error=Not Found")
    void unknownPathHasChineseEnvelope() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("接口不存在"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("/api/nope")))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @DisplayName("Accept 是 xml 时回中文 406，不是空 body")
    void notAcceptableHasChineseEnvelope() throws Exception {
        mockMvc.perform(get("/api/counters/demo").accept(org.springframework.http.MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable())
                .andExpect(jsonPath("$.title").value("不支持的响应类型"));
    }

    @Test
    @DisplayName("DELETE 一个从未存在的计数器是幂等的，快照里不会多出这一条")
    void deleteMissingCounterIsIdempotent() throws Exception {
        mockMvc.perform(delete("/api/counters/never-existed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.value").value(0));

        mockMvc.perform(get("/api/counters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.never-existed").doesNotExist());
    }
}