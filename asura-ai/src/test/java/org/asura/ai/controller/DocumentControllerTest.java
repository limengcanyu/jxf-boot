package org.asura.ai.controller;

import org.asura.ai.common.dto.PageResponse;
import org.asura.ai.dto.AdvancedSearchRequest;
import org.asura.ai.entity.Document;
import org.asura.ai.security.JwtTokenProvider;
import org.asura.ai.service.DocumentService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 文档管理接口的 Web 层切片测试。
 *
 * <p>两处容易踩的地方记在这里：
 * <ul>
 *   <li>{@code JwtAuthenticationFilter} 是 {@code Filter} 类型，会被 {@code @WebMvcTest} 的切片规则一并捞进容器，
 *       而它的依赖 {@code JwtTokenProvider} 不在切片里，导致整个上下文起不来。所以这里 mock 掉 provider，
 *       并用 {@code addFilters = false} 关掉过滤链 —— 认证不是这一层的测试目标。</li>
 *   <li>上传接口收的是 {@code MultipartFile}，Spring 会把请求里的 part 重新包一层，
 *       测试里造的那个实例和进入 controller 的实例不是同一个对象，
 *       {@code when(service.uploadDocument(file, null))} 永远匹配不上，必须用匹配器。</li>
 * </ul>
 */
@WebMvcTest(DocumentController.class)
@AutoConfigureMockMvc(addFilters = false)
class DocumentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DocumentService documentService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    private static Document document() {
        Document document = new Document();
        document.setId("doc-1");
        document.setFilename("a.txt");
        return document;
    }

    @Test
    void uploadReturnsDocumentAndDelegatesWithoutCategory() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "a.txt", "text/plain", "hello".getBytes());
        when(documentService.uploadDocument(any(), isNull())).thenReturn(document());

        mockMvc.perform(multipart("/api/documents/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("doc-1"))
                .andExpect(jsonPath("$.filename").value("a.txt"));
    }

    @Test
    void pagedListIsWrappedInPageResponse() throws Exception {
        when(documentService.getDocuments(0, 10, null))
                .thenReturn(new PageResponse<>(List.of(document()), 1L, 0, 10));

        mockMvc.perform(get("/api/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value("doc-1"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.pageNumber").value(0));
    }

    @Test
    void allReturnsFlatArray() throws Exception {
        when(documentService.getAllDocuments()).thenReturn(List.of(document()));

        mockMvc.perform(get("/api/documents/all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].id").value("doc-1"));
    }

    @Test
    void getByIdReturnsDocument() throws Exception {
        when(documentService.getDocumentById("doc-1")).thenReturn(document());

        mockMvc.perform(get("/api/documents/doc-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("doc-1"));
    }

    @Test
    void getByIdReturns404WhenServiceReturnsNull() throws Exception {
        when(documentService.getDocumentById("missing")).thenReturn(null);

        mockMvc.perform(get("/api/documents/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    void deleteReturns204AndDelegatesToService() throws Exception {
        mockMvc.perform(delete("/api/documents/doc-1"))
                .andExpect(status().isNoContent());

        verify(documentService).deleteDocument("doc-1");
    }

    @Test
    void advancedSearchParsesKeywordFromBody() throws Exception {
        when(documentService.advancedSearch(any(AdvancedSearchRequest.class))).thenReturn(List.of(document()));

        mockMvc.perform(post("/api/documents/search")
                        .contentType("application/json")
                        .content("{\"keyword\":\"合同\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("doc-1"));

        ArgumentCaptor<AdvancedSearchRequest> captor = ArgumentCaptor.forClass(AdvancedSearchRequest.class);
        verify(documentService).advancedSearch(captor.capture());
        assertThat(captor.getValue().getKeyword()).isEqualTo("合同");
    }

    @Test
    void contentEndpointReturnsPlainText() throws Exception {
        when(documentService.getDocumentContent("doc-1")).thenReturn("第一段\n\n第二段");

        mockMvc.perform(get("/api/documents/doc-1/content"))
                .andExpect(status().isOk())
                .andExpect(content().string("第一段\n\n第二段"));
    }

    @Test
    void contentEndpointReturns404WhenServiceReturnsNull() throws Exception {
        when(documentService.getDocumentContent("missing")).thenReturn(null);

        mockMvc.perform(get("/api/documents/missing/content"))
                .andExpect(status().isNotFound());
    }

    @Test
    void updateReturns404WhenServiceReturnsNull() throws Exception {
        when(documentService.updateDocument(any(), any())).thenReturn(null);

        mockMvc.perform(put("/api/documents/doc-1")
                        .contentType("application/json")
                        .content("{\"filename\":\"b.txt\"}"))
                .andExpect(status().isNotFound());
    }
}