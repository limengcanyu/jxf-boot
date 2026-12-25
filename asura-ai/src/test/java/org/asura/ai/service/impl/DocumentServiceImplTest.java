package org.asura.ai.service.impl;

import org.asura.ai.dto.AdvancedSearchRequest;
import org.asura.ai.dto.PageResponse;
import org.asura.ai.entity.Document;
import org.asura.ai.entity.DocumentChunk;
import org.asura.ai.mapper.DocumentChunkMapper;
import org.asura.ai.mapper.DocumentMapper;
import org.asura.ai.service.DocumentProcessingService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 文档 CRUD，不启 Spring。
 *
 * <p>重点钉两件事：上传时必须把文档主键传给切片服务（否则切出来的块回指不到源文档），
 * 删除时必须连块和向量一起清（早先只删 documents 一行，删完的文档还能被 RAG 检索到）。
 */
class DocumentServiceImplTest {

    private final DocumentMapper documentMapper = mock(DocumentMapper.class);
    private final DocumentChunkMapper chunkMapper = mock(DocumentChunkMapper.class);
    private final DocumentProcessingService processingService = mock(DocumentProcessingService.class);
    private final SqlSessionTemplate sqlSessionTemplate = mock(SqlSessionTemplate.class);
    private final VectorStore vectorStore = mock(VectorStore.class);

    private final DocumentServiceImpl service = new DocumentServiceImpl();

    /**
     * LambdaQueryWrapper 要靠 MyBatis-Plus 的列名缓存把 {@code Document::getTitle} 翻成列名，
     * 纯单测里没人建这份缓存，不预热会抛 "can not find lambda cache for this entity"。
     */
    @BeforeAll
    static void primeTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), Document.class);
    }

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "documentMapper", documentMapper);
        ReflectionTestUtils.setField(service, "documentChunkMapper", chunkMapper);
        ReflectionTestUtils.setField(service, "documentProcessingService", processingService);
        ReflectionTestUtils.setField(service, "sqlSessionTemplate", sqlSessionTemplate);
        ReflectionTestUtils.setField(service, "vectorStore", vectorStore);
    }

    private static MockMultipartFile file(String name) {
        return new MockMultipartFile("file", name, "text/plain", "hello".getBytes());
    }

    private static Document document(String id, String categoryId) {
        Document d = new Document();
        d.setId(id);
        d.setOriginalFilename(id + ".txt");
        d.setCategoryId(categoryId);
        return d;
    }

    @Test
    @DisplayName("上传时补齐元信息，并把文档主键交给切片服务")
    void uploadFillsMetadataAndPassesDocumentId() {
        when(processingService.processAndStore(any(MultipartFile.class), anyString())).thenReturn(3);

        Document saved = service.uploadDocument(file("note.txt"), "cat-7");

        assertThat(saved.getId()).isNotBlank();
        assertThat(saved.getOriginalFilename()).isEqualTo("note.txt");
        assertThat(saved.getFileType()).isEqualTo("text/plain");
        assertThat(saved.getFileSize()).isEqualTo(5L);
        assertThat(saved.getCategoryId()).isEqualTo("cat-7");
        // 存储名是「另一个 UUID + 原文件名」，与主键不是同一个 UUID，这里只钉形状
        assertThat(saved.getFilename())
                .matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}-note\\.txt");
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getUpdatedAt())
                .as("上传后 updatedAt 为空，后续按更新时间排序/展示会带 null")
                .isNotNull();

        verify(documentMapper).insert(saved);
        // 关键：传的是刚生成的主键，不是 null
        verify(processingService).processAndStore(any(MultipartFile.class), eq(saved.getId()));
    }

    @Test
    @DisplayName("不带分类上传时 categoryId 为空")
    void uploadWithoutCategoryKeepsNullCategory() {
        when(processingService.processAndStore(any(MultipartFile.class), anyString())).thenReturn(1);

        Document saved = service.uploadDocument(file("a.txt"));

        assertThat(saved.getCategoryId()).isNull();
        verify(processingService).processAndStore(any(MultipartFile.class), eq(saved.getId()));
    }

    @Test
    @DisplayName("批量上传逐个入库，每个文件各切一次")
    void batchUploadInsertsEachFile() {
        when(processingService.processAndStore(any(MultipartFile.class), anyString())).thenReturn(2);

        List<Document> saved = service.batchUploadDocuments(List.of(file("a.txt"), file("b.txt")), "cat-1");

        assertThat(saved).hasSize(2);
        assertThat(saved).extracting(Document::getOriginalFilename).containsExactly("a.txt", "b.txt");
        verify(documentMapper, times(2)).insert(any(Document.class));
        verify(processingService, times(2)).processAndStore(any(MultipartFile.class), anyString());
    }

    @Test
    @DisplayName("单项查询直接透传 mapper")
    void getDocumentByIdDelegates() {
        Document d = document("d1", null);
        when(documentMapper.selectById("d1")).thenReturn(d);

        assertThat(service.getDocumentById("d1")).isSameAs(d);
    }

    @Test
    @DisplayName("分页：翻页交给 SQL 的 LIMIT，不再把整表读进内存")
    void getDocumentsDelegatesPagingToSql() {
        when(documentMapper.selectByPage(anyMap()))
                .thenReturn(List.of(document("d1", null), document("d2", null)))
                .thenReturn(List.of(document("d3", null)));
        when(documentMapper.countByCategory(null)).thenReturn(3L);

        PageResponse<Document> first = service.getDocuments(0, 2, null);
        assertThat(first.getContent()).extracting(Document::getId).containsExactly("d1", "d2");
        assertThat(first.getTotalElements()).isEqualTo(3);
        assertThat(first.getTotalPages()).isEqualTo(2);

        PageResponse<Document> second = service.getDocuments(1, 2, null);
        assertThat(second.getContent()).extracting(Document::getId).containsExactly("d3");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(documentMapper, times(2)).selectByPage(params.capture());
        assertThat(params.getAllValues().get(0))
                .containsEntry("offset", 0L).containsEntry("size", 2);
        assertThat(params.getAllValues().get(1))
                .containsEntry("offset", 2L).containsEntry("size", 2);
        // 列表查询不该走 selectList(null)：那条路会把 LONGTEXT 正文整表读进堆
        verify(documentMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("分页越界返回空页，total 仍然是对的")
    void getDocumentsBeyondLastPageReturnsEmpty() {
        when(documentMapper.selectByPage(anyMap())).thenReturn(List.of());
        when(documentMapper.countByCategory(null)).thenReturn(1L);

        PageResponse<Document> page = service.getDocuments(5, 10, null);

        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("按分类筛选下推到 SQL，不是查完全表再过滤")
    void getDocumentsFiltersByCategory() {
        when(documentMapper.selectByPage(anyMap())).thenReturn(List.of(document("d1", "cat-1")));
        when(documentMapper.countByCategory("cat-1")).thenReturn(2L);

        PageResponse<Document> page = service.getDocuments(0, 10, "cat-1");

        assertThat(page.getContent()).extracting(Document::getId).containsExactly("d1");
        assertThat(page.getTotalElements()).isEqualTo(2);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(documentMapper).selectByPage(params.capture());
        assertThat(params.getValue()).containsEntry("categoryId", "cat-1");
    }

    @Test
    @DisplayName("空白分类等同于不筛选")
    void getDocumentsTreatsBlankCategoryAsNoFilter() {
        when(documentMapper.selectByPage(anyMap())).thenReturn(List.of());

        service.getDocuments(0, 10, "  ");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(documentMapper).selectByPage(params.capture());
        assertThat(params.getValue()).doesNotContainKey("categoryId");
        verify(documentMapper).countByCategory(null);
    }

    @Test
    @DisplayName("页码为负必须报错：原来会 get(-10) 抛 IndexOutOfBounds，前端只看到 500")
    void getDocumentsRejectsNegativePage() {
        assertThatThrownBy(() -> service.getDocuments(-1, 10, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("页码不能为负");
        verify(documentMapper, never()).selectByPage(anyMap());
    }

    @Test
    @DisplayName("每页数量越界报错，且挡住把整表一次拖进内存")
    void getDocumentsRejectsBadSize() {
        assertThatThrownBy(() -> service.getDocuments(0, 0, null))
                .hasMessageContaining("每页数量必须在 1..200 之间");
        assertThatThrownBy(() -> service.getDocuments(0, 201, null))
                .hasMessageContaining("每页数量必须在 1..200 之间");
        verify(documentMapper, never()).selectByPage(anyMap());
    }

    @Test
    @DisplayName("超大页码的 offset 用 long 算，不会溢出成负数")
    void getDocumentsDoesNotOverflowOffset() {
        when(documentMapper.selectByPage(anyMap())).thenReturn(List.of());

        service.getDocuments(Integer.MAX_VALUE, 10, null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(documentMapper).selectByPage(params.capture());
        assertThat(params.getValue()).containsEntry("offset", (long) Integer.MAX_VALUE * 10);
    }

    @Test
    @DisplayName("更新：存在才写，字段以入参为准")
    void updateDocumentWritesWhenExists() {
        Document existing = document("d1", "old");
        when(documentMapper.selectById("d1")).thenReturn(existing);

        Document patch = new Document();
        patch.setOriginalFilename("new.txt");
        patch.setFileType("text/markdown");
        patch.setCategoryId("new-cat");

        Document result = service.updateDocument("d1", patch);

        assertThat(result).isSameAs(existing);
        assertThat(existing.getOriginalFilename()).isEqualTo("new.txt");
        assertThat(existing.getFileType()).isEqualTo("text/markdown");
        assertThat(existing.getCategoryId()).isEqualTo("new-cat");
        assertThat(existing.getUpdatedAt()).isNotNull();
        verify(documentMapper).updateById(existing);
    }

    @Test
    @DisplayName("更新文档：title/author 传了就生效，原来收了也当没收到")
    void updateDocumentAcceptsTitleAndAuthor() {
        Document existing = document("d1", "old");
        existing.setTitle("旧标题");
        existing.setAuthor("旧作者");
        when(documentMapper.selectById("d1")).thenReturn(existing);

        Document patch = new Document();
        patch.setTitle("新标题");
        patch.setAuthor("赵强");

        Document result = service.updateDocument("d1", patch);

        assertThat(result.getTitle()).isEqualTo("新标题");
        assertThat(result.getAuthor()).isEqualTo("赵强");
    }

    @Test
    @DisplayName("更新文档：没传的字段不能被 null 覆盖")
    void updateDocumentKeepsFieldsThatAreNotSent() {
        Document existing = document("d1", "old.txt");
        existing.setOriginalFilename("old.txt");
        existing.setFileType("text/plain");
        existing.setTitle("旧标题");
        existing.setAuthor("旧作者");
        existing.setCategoryId("c-old");
        when(documentMapper.selectById("d1")).thenReturn(existing);

        Document patch = new Document();
        patch.setTitle("只改标题");

        service.updateDocument("d1", patch);

        // 原来无条件 set：PUT {"title":"x"} 会把这三列全写成 null，前端看不到任何报错
        assertThat(existing.getOriginalFilename()).isEqualTo("old.txt");
        assertThat(existing.getFileType()).isEqualTo("text/plain");
        assertThat(existing.getCategoryId()).isEqualTo("c-old");
        assertThat(existing.getAuthor()).isEqualTo("旧作者");
        assertThat(existing.getTitle()).isEqualTo("只改标题");
    }

    @Test
    @DisplayName("更新不存在的文档：返回 null 且不落库")
    void updateMissingDocumentIsNoop() {
        when(documentMapper.selectById("nope")).thenReturn(null);

        assertThat(service.updateDocument("nope", new Document())).isNull();
        verify(documentMapper, never()).updateById(any(Document.class));
    }

    @Test
    @DisplayName("读全文：有块时按序号拼接，与检索用同一份内容")
    void getContentJoinsChunksInOrder() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of(
                chunk("c2", 1, "第二段"), chunk("c1", 0, "第一段")));

        assertThat(service.getDocumentContent("d1")).isEqualTo("第一段\n\n第二段");
        verify(documentMapper, never()).selectById(anyString());
    }

    @Test
    @DisplayName("读全文：没有块时退回 documents.content")
    void getContentFallsBackToDocumentColumn() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of());
        Document d = document("d1", null);
        d.setContent("整篇正文");
        when(documentMapper.selectById("d1")).thenReturn(d);

        assertThat(service.getDocumentContent("d1")).isEqualTo("整篇正文");
    }

    @Test
    @DisplayName("读全文：块和文档都没有时返回 null")
    void getContentReturnsNullWhenNothingFound() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of());
        when(documentMapper.selectById("d1")).thenReturn(null);

        assertThat(service.getDocumentContent("d1")).isNull();
    }

    @Test
    @DisplayName("删除时连块和向量一起清，不留脏数据")
    void deleteAlsoRemovesChunksAndVectors() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of(
                chunk("c1", 0, "a"), chunk("c2", 1, "b")));

        service.deleteDocument("d1");

        verify(vectorStore).delete(anyList());
        verify(chunkMapper).deleteByDocumentId("d1");
        verify(documentMapper).deleteById("d1");
    }

    @Test
    @DisplayName("删除没有块的文档：不碰向量库")
    void deleteWithoutChunksSkipsVectorStore() {
        when(chunkMapper.selectByDocumentId("d1")).thenReturn(List.of());

        service.deleteDocument("d1");

        verify(vectorStore, never()).delete(anyList());
        verify(chunkMapper, never()).deleteByDocumentId(anyString());
        verify(documentMapper).deleteById("d1");
    }

    @Test
    @DisplayName("关键词搜索直接走 mapper 里的 SQL")
    void searchDocumentsUsesNamedStatement() {
        List<Document> hits = List.of(document("d1", null));
        when(sqlSessionTemplate.<Document>selectList("org.asura.ai.mapper.DocumentMapper.searchByKeyword", "rag"))
                .thenReturn(hits);

        assertThat(service.searchDocuments("rag")).isSameAs(hits);
    }

    @Test
    @DisplayName("分页搜索：offset 按页码换算，总数单独查")
    void pagedSearchComputesOffset() {
        when(sqlSessionTemplate.<Document>selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), any()))
                .thenReturn(List.of(document("d2", null)));
        when(sqlSessionTemplate.<Long>selectOne("org.asura.ai.mapper.DocumentMapper.countByKeyword", "rag"))
                .thenReturn(7L);

        PageResponse<Document> page = service.searchDocuments("rag", 2, 3);

        assertThat(page.getTotalElements()).isEqualTo(7);
        assertThat(page.getPageNumber()).isEqualTo(2);
        assertThat(page.getContent()).extracting(Document::getId).containsExactly("d2");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(sqlSessionTemplate).selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), params.capture());
        assertThat(params.getValue())
                .containsEntry("offset", 6L).containsEntry("size", 3).containsEntry("keyword", "rag");
    }

    @Test
    @DisplayName("空白关键词直接拒：SQL 里 LIKE CONCAT('%', NULL, '%') 不报错，只是永远搜不到")
    void pagedSearchRejectsBlankKeyword() {
        assertThatThrownBy(() -> service.searchDocuments("   ", 0, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("搜索关键词不能为空");
        assertThatThrownBy(() -> service.searchDocuments(null, 0, 10))
                .hasMessageContaining("搜索关键词不能为空");
        verify(sqlSessionTemplate, never())
                .selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), any());
    }

    @Test
    @DisplayName("搜索前先转义通配符：% _ \\ 都成字面量，两个入口一致")
    void searchEscapesWildcardsBeforeHittingSql() {
        service.searchDocuments("50%_A");

        verify(sqlSessionTemplate).selectList("org.asura.ai.mapper.DocumentMapper.searchByKeyword", "50\\%\\_A");

        when(sqlSessionTemplate.<Document>selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), any()))
                .thenReturn(List.of());
        when(sqlSessionTemplate.<Long>selectOne("org.asura.ai.mapper.DocumentMapper.countByKeyword", "50\\%\\_A"))
                .thenReturn(0L);

        service.searchDocuments("50%_A", 0, 10);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(sqlSessionTemplate).selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), params.capture());
        // 没转义时搜一个 % 就是全表，而且不报错
        assertThat(params.getValue()).containsEntry("keyword", "50\\%\\_A");
        verify(sqlSessionTemplate).selectOne("org.asura.ai.mapper.DocumentMapper.countByKeyword", "50\\%\\_A");
    }

    @Test
    @DisplayName("高级搜索的正文条件要查 document_chunks：新上传文档的 documents.content 是 NULL")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void advancedSearchChecksChunkTableForBody() {
        AdvancedSearchRequest req = new AdvancedSearchRequest();
        req.setKeyword("100%");

        service.advancedSearch(req);

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(documentMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertThat(sql).contains("document_chunks").contains("original_filename");

        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue();
        assertThat(wrapper.getParamNameValuePairs().values()).contains("%100\\%%");
    }

    @Test
    @DisplayName("分页搜索也要挡负数页码与非法每页数量")
    void pagedSearchValidatesPaging() {
        assertThatThrownBy(() -> service.searchDocuments("rag", -1, 10))
                .hasMessageContaining("页码不能为负");
        assertThatThrownBy(() -> service.searchDocuments("rag", 0, 500))
                .hasMessageContaining("每页数量必须在 1..200 之间");
        assertThatThrownBy(() -> service.searchDocuments("rag", 0, 0))
                .hasMessageContaining("每页数量必须在 1..200 之间");
    }

    @Test
    @DisplayName("count 语句返回 null 时总数按 0 算，不把 null 塞进响应体")
    void pagedSearchTreatsNullCountAsZero() {
        when(sqlSessionTemplate.<Document>selectList(eq("org.asura.ai.mapper.DocumentMapper.searchByKeywordPage"), any()))
                .thenReturn(List.of());
        when(sqlSessionTemplate.<Long>selectOne("org.asura.ai.mapper.DocumentMapper.countByKeyword", "rag"))
                .thenReturn(null);

        assertThat(service.searchDocuments("rag", 0, 10).getTotalElements()).isZero();
    }

    @Test
    @DisplayName("高级搜索的空条件不加任何 where，只按创建时间倒序")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void advancedSearchWithEmptyRequestOnlySorts() {
        Document hit = document("doc-1", null);
        when(documentMapper.selectList(any())).thenReturn(List.of(hit));

        List<Document> found = service.advancedSearch(new AdvancedSearchRequest());

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(documentMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertThat(sql).doesNotContain("WHERE").contains("ORDER BY");
        // 返回 mapper 的结果本身；恒返回空列表时接口"永远搜不到东西"却不报错
        assertThat(found).containsExactly(hit);
    }

    @Test
    @DisplayName("高级搜索把关键词、分类、作者、时间区间都带上")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void advancedSearchBuildsAllConditions() {
        AdvancedSearchRequest req = new AdvancedSearchRequest();
        req.setKeyword("向量");
        req.setCategoryId("cat-9");
        req.setAuthor("rock");
        req.setStartDate(LocalDateTime.of(2026, 1, 1, 0, 0));
        req.setEndDate(LocalDateTime.of(2026, 12, 31, 23, 59));

        service.advancedSearch(req);

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(documentMapper).selectList(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        // 四类条件都要落到 SQL 上：关键词（标题/正文各一个 like）、分类、作者、创建时间区间
        assertThat(sql)
                .contains("title")
                .contains("content")
                .contains("category_id")
                .contains("author")
                .contains("created_at")
                .contains("ORDER BY");
        // 时间区间是两个独立条件（>= 起、<= 止），不是包在一起的一个
        assertThat(sql).contains("created_at >=").contains("created_at <=");

        // 分类按字符串绑定：早年 DTO 用 Long，绑出去是 bigint，PostgreSQL 拿它比 varchar 会直接报错
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue();
        assertThat(wrapper.getParamNameValuePairs().values())
                .contains("cat-9")
                .anyMatch(v -> v instanceof LocalDateTime);
    }

    private static DocumentChunk chunk(String id, int index, String content) {
        DocumentChunk c = new DocumentChunk();
        c.setId(id);
        c.setDocumentId("d1");
        c.setChunkIndex(index);
        c.setContent(content);
        return c;
    }

    @Test
    @DisplayName("getAllDocuments 直接全表查（不分页）")
    void getAllDocumentsQueriesTable() {
        java.util.List<org.asura.ai.entity.Document> all =
                java.util.List.of(new org.asura.ai.entity.Document());
        org.mockito.Mockito.when(documentMapper.selectList(org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(all);

        assertThat(service.getAllDocuments()).isSameAs(all);
    }
}
