package org.asura.tree.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口层契约。
 *
 * <p>重点在"请求体传坏了怎么回应"：整改前没有异常出口，坏 JSON 走 Spring 默认响应，
 * 里面带着完全限定类名与字节偏移；空 body 的 message 里甚至有 controller 的完整方法签名。
 */
@SpringBootTest
@AutoConfigureMockMvc
class TreeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("完整树：三个根节点，子节点已按名称排序")
    void demoReturnsWholeForest() throws Exception {
        mockMvc.perform(get("/api/tree/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].id").value("root01"))
                .andExpect(jsonPath("$[1].id").value("root02"))
                .andExpect(jsonPath("$[2].id").value("root03"))
                // root01 的直接子节点只有 folder01。再下一层用 Collator(CHINA) 按中文名排序：
                // 模版01(m) < 文(m) 打头，故顺序是 模版01、文件01、文件夹0101。
                .andExpect(jsonPath("$[0].children.length()").value(1))
                .andExpect(jsonPath("$[0].children[0].id").value("folder01"))
                .andExpect(jsonPath("$[0].children[0].children.length()").value(3))
                .andExpect(jsonPath("$[0].children[0].children[0].id").value("template01"))
                .andExpect(jsonPath("$[0].children[0].children[2].id").value("folder0101"));
    }

    @Test
    @DisplayName("节点只序列化五个字段，派生方法不会漏到响应里")
    void nodeHasExactlyFiveFields() throws Exception {
        // 整改前 TreeNode 上有个 isFolder()，Jackson 会把它当属性输出成 "folder":true/false。
        // 方法删掉之后响应里不应再出现 "folder": 这个键（注意 "type":"folder" 仍然会有，不带冒号后面紧跟的是值）。
        String body = mockMvc.perform(get("/api/tree/demo"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("\"id\":").contains("\"name\":").contains("\"type\":")
                .contains("\"parentId\":").contains("\"children\":");
        assertThat(body).doesNotContain("\"folder\":").doesNotContain("\"leaf\":");
    }

    @Test
    @DisplayName("空条件返回完整树")
    void emptyCriteriaReturnsWholeForest() throws Exception {
        mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    @DisplayName("body 为 JSON null 被当作缺失，返回 400 而不是默默返回整棵树")
    void nullBodyIsRejected() throws Exception {
        // @RequestBody 是 required=true：body 内容为 null 与"没给 body"同样处理。
        // 想表达"无条件"请传 {}，不要靠 null。
        mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content("null"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请求体不能为空"));
    }

    @Test
    @DisplayName("按名称过滤时父级路径保留")
    void filterByNameKeepsPath() throws Exception {
        mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content("{\"nameKeyword\":\"检查单\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("root02"))
                .andExpect(jsonPath("$[0].children[0].children[0].id").value("checklist02"));
    }

    @Test
    @DisplayName("folderId 指向不存在的节点时返回空数组而不是 404")
    void unknownFolderReturnsEmptyArray() throws Exception {
        mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content("{\"folderId\":\"not-exists\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("坏 JSON 返回 400，消息里不带包名与字节偏移")
    void malformedJsonGivesReadableError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content("{oops"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("Unexpected character");
        assertThat(body).doesNotContain("org.asura")
                .doesNotContain("byte offset")
                .doesNotContain("StreamReadFeature");
    }

    @Test
    @DisplayName("空请求体返回 400，消息里不带 controller 方法签名")
    void emptyBodyGivesReadableError() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content(""))
                .andExpect(status().isBadRequest())
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("请求体不能为空");
        assertThat(body).doesNotContain("org.asura").doesNotContain("query(");
    }

    @Test
    @DisplayName("数字被强制转成字符串：folderId=123 不会 400，而是当成 id \"123\" 查不到")
    void numericFolderIdIsCoerced() throws Exception {
        // Jackson 默认开 ALLOW_COERCION_OF_SCALARS，数字会被转成字符串。
        // 钉住这个行为：如果哪天有人把强制转换关掉，这里会变成 400，是行为变更而不是 bug 修复。
        mockMvc.perform(post("/api/tree/query")
                        .contentType("application/json")
                        .content("{\"folderId\":123}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("未知路径仍是 404")
    void unknownPath() throws Exception {
        mockMvc.perform(get("/api/tree/nope"))
                .andExpect(status().isNotFound());
    }
}
