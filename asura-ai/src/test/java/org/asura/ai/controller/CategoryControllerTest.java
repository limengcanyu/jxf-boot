package org.asura.ai.controller;

import org.asura.ai.entity.DocumentCategory;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.CategoryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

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
 * 分类接口的 Web 层切片，关掉过滤链（认证不在这层测）。
 *
 * <p>树接口要断言嵌套形状：之前 {@code DocumentCategory} 没有 children 字段，
 * 这个接口实际返回的是根节点扁平列表，接口 200 但前端永远展开不出子分类。
 */
@WebMvcTest(CategoryController.class)
@AutoConfigureMockMvc(addFilters = false)
class CategoryControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CategoryService categoryService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static DocumentCategory category(String id, String name) {
        DocumentCategory c = new DocumentCategory();
        c.setId(id);
        c.setName(name);
        return c;
    }

    @Test
    void createReturnsSavedCategory() throws Exception {
        when(categoryService.createCategory(any(DocumentCategory.class)))
                .thenAnswer(inv -> {
                    DocumentCategory c = inv.getArgument(0);
                    c.setId("c-1");
                    return c;
                });

        mvc.perform(post("/api/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"技术\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("c-1"))
                .andExpect(jsonPath("$.name").value("技术"));
    }

    @Test
    void listReturnsAll() throws Exception {
        when(categoryService.getAllCategories())
                .thenReturn(List.of(category("c-1", "技术"), category("c-2", "生活")));

        mvc.perform(get("/api/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].name").value("生活"));
    }

    @Test
    void treeKeepsNestedChildren() throws Exception {
        DocumentCategory parent = category("c-1", "技术");
        parent.setChildren(List.of(category("c-1-1", "后端")));
        when(categoryService.getCategoryTree()).thenReturn(List.of(parent));

        mvc.perform(get("/api/categories/tree"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("技术"))
                .andExpect(jsonPath("$[0].children[0].name").value("后端"));
    }

    @Test
    void getByIdReturns404WhenMissing() throws Exception {
        when(categoryService.getCategoryById("nope")).thenReturn(null);

        mvc.perform(get("/api/categories/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("分类不存在：nope"));
    }

    @Test
    void updatePassesPathIdAndBody() throws Exception {
        when(categoryService.updateCategory(eq("c-1"), any(DocumentCategory.class)))
                .thenReturn(category("c-1", "技术改"));

        mvc.perform(put("/api/categories/c-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"技术改\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("技术改"));

        verify(categoryService).updateCategory(eq("c-1"), any(DocumentCategory.class));
    }

    @Test
    void deleteReturns204() throws Exception {
        mvc.perform(delete("/api/categories/c-1"))
                .andExpect(status().isNoContent());

        verify(categoryService).deleteCategory("c-1");
    }

    @Test
    @DisplayName("按 id 查得到返回 200，查不到返回 404")
    void getByIdDistinguishesFoundFromMissing() throws Exception {
        when(categoryService.getCategoryById("c-1")).thenReturn(category("c-1", "技术"));
        when(categoryService.getCategoryById("missing")).thenReturn(null);

        mvc.perform(get("/api/categories/c-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("技术"));
        mvc.perform(get("/api/categories/missing"))
                .andExpect(status().isNotFound());
    }
}
