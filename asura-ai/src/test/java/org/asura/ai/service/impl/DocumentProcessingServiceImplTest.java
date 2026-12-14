package org.asura.ai.service.impl;

import org.asura.ai.entity.DocumentChunk;
import org.asura.ai.mapper.DocumentChunkMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 解析 → 切块 → 双写，不启 Spring。
 *
 * <p>这里最容易出的错是"表里有块、向量库里没有"或者反过来：检索命中的 id 回查不到原文。
 * 所以每次断言都要同时看 {@code document_chunks} 的行和 {@code vectorStore.add} 收到的 id。
 */
class DocumentProcessingServiceImplTest {

    private final VectorStore vectorStore = mock(VectorStore.class);
    private final DocumentChunkMapper chunkMapper = mock(DocumentChunkMapper.class);
    private final DocumentProcessingServiceImpl service = new DocumentProcessingServiceImpl();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "vectorStore", vectorStore);
        ReflectionTestUtils.setField(service, "documentChunkMapper", chunkMapper);
    }

    private static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "text/plain", content.getBytes());
    }

    // ---------- 切块规则 ----------

    @Test
    @DisplayName("短文本不切，原样一块")
    void shortTextIsSingleChunk() {
        assertThat(service.split("短短一段话")).containsExactly("短短一段话");
    }

    @Test
    @DisplayName("长文本没有换行时硬切：每块不超过 400 字，相邻块有 80 字重叠")
    void longTextIsHardCutWithOverlap() {
        String text = "字".repeat(1000);

        List<String> chunks = service.split(text);

        assertThat(chunks).hasSize(3);
        assertThat(chunks).allSatisfy(c -> assertThat(c.length()).isLessThanOrEqualTo(400));
        assertThat(chunks.get(0).length()).isEqualTo(400);
        assertThat(chunks.get(1).length()).isEqualTo(400);
        assertThat(chunks.get(2).length()).isEqualTo(360);
        // 第二块的前 80 字必须与第一块尾部相同，否则被切断的句子两头都读不全
        assertThat(chunks.get(1).substring(0, 80)).isEqualTo(chunks.get(0).substring(320));
    }

    @Test
    @DisplayName("换行落在后半段时优先在换行处断开")
    void breaksAtNewlineWhenItIsPastHalfway() {
        String text = "x".repeat(300) + "\n" + "y".repeat(300);

        List<String> chunks = service.split(text);

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0)).hasSize(300).doesNotContain("\n");
        assertThat(chunks.get(1)).endsWith("y".repeat(300));
    }

    @Test
    @DisplayName("空白文本切不出块")
    void blankTextYieldsNoChunks() {
        assertThat(service.split("")).isEmpty();
        assertThat(service.split("   \n  ")).isEmpty();
    }

    // ---------- 解析入口 ----------

    @Test
    @DisplayName("没有扩展名的文件按纯文本读")
    void filenameWithoutExtensionIsTreatedAsText() {
        List<Document> parsed = service.processFile(file("README", "简历内容"));

        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0).getText()).isEqualTo("简历内容");
        assertThat(parsed.get(0).getMetadata()).containsEntry("filename", "README");
    }

    @Test
    @DisplayName("扩展名大小写不影响分派")
    void uppercaseExtensionIsTreatedAsText() {
        List<Document> parsed = service.processFile(file("NOTE.TXT", "abc"));

        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0).getText()).isEqualTo("abc");
    }

    @Test
    @DisplayName("文件名为空直接拒绝，不往下走到解析器")
    void nullFilenameRejected() {
        // MockMultipartFile 会把 null 文件名换成空串，这里用 mock 才能真正造出 null
        MultipartFile file = mock(MultipartFile.class);
        when(file.getOriginalFilename()).thenReturn(null);

        assertThatThrownBy(() -> service.processFile(file))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("文件名不能为空");
    }

    @Test
    @DisplayName("读文件 IO 失败包装成 IllegalStateException，不把 IOException 漏到接口层")
    void ioFailureIsWrapped() throws IOException {
        MultipartFile broken = mock(MultipartFile.class);
        when(broken.getOriginalFilename()).thenReturn("a.txt");
        when(broken.getBytes()).thenThrow(new IOException("磁盘炸了"));

        assertThatThrownBy(() -> service.processFile(broken))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("a.txt");
    }

    // ---------- 双写 ----------

    @Test
    @DisplayName("一块文本：表里落一行、向量库落一条，两边 id 相同")
    void processAndStoreWritesBothSidesWithSameId() {
        int count = service.processAndStore(file("a.txt", "只有一句话"), "doc-1");

        assertThat(count).isEqualTo(1);

        ArgumentCaptor<DocumentChunk> row = ArgumentCaptor.forClass(DocumentChunk.class);
        verify(chunkMapper).insert(row.capture());
        DocumentChunk chunk = row.getValue();
        assertThat(chunk.getId()).isNotBlank();
        assertThat(chunk.getDocumentId()).isEqualTo("doc-1");
        assertThat(chunk.getChunkIndex()).isZero();
        assertThat(chunk.getContent()).isEqualTo("只有一句话");
        assertThat(chunk.getCreatedAt()).isNotNull();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> vectors = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(vectors.capture());
        List<Document> stored = vectors.getValue();
        assertThat(stored).hasSize(1);
        // 检索命中后要能拿这个 id 回到 document_chunks 的同一行
        assertThat(stored.get(0).getId()).isEqualTo(chunk.getId());
        assertThat(stored.get(0).getText()).isEqualTo("只有一句话");
        assertThat(stored.get(0).getMetadata())
                .containsEntry(DocumentProcessingServiceImpl.META_DOCUMENT_ID, "doc-1")
                .containsEntry(DocumentProcessingServiceImpl.META_CHUNK_INDEX, 0)
                .containsEntry("filename", "a.txt");
    }

    @Test
    @DisplayName("长文本切成多块时序号连续递增")
    void chunkIndexIncreasesAcrossSplits() {
        int count = service.processAndStore(file("long.txt", "字".repeat(1000)), "doc-2");

        assertThat(count).isEqualTo(3);
        ArgumentCaptor<DocumentChunk> rows = ArgumentCaptor.forClass(DocumentChunk.class);
        verify(chunkMapper, times(3)).insert(rows.capture());
        assertThat(rows.getAllValues()).extracting(DocumentChunk::getChunkIndex).containsExactly(0, 1, 2);
        assertThat(rows.getAllValues()).allSatisfy(r -> assertThat(r.getDocumentId()).isEqualTo("doc-2"));
        verify(vectorStore).add(anyList());
    }

    @Test
    @DisplayName("空文件：不落表、不写向量，返回 0")
    void emptyFileStoresNothing() {
        int count = service.processAndStore(file("empty.txt", ""), "doc-3");

        assertThat(count).isZero();
        verify(chunkMapper, never()).insert(any(DocumentChunk.class));
        verify(vectorStore, never()).add(anyList());
    }

    @Test
    @DisplayName("解析出空白内容：同样什么都不写")
    void whitespaceOnlyContentStoresNothing() {
        DocumentProcessingServiceImpl spied = spy(service);
        doReturn(List.of(new Document("   "))).when(spied).processFile(any(MultipartFile.class));

        assertThat(spied.processAndStore(file("blank.txt", ""), "doc-4")).isZero();
        verify(chunkMapper, never()).insert(any(DocumentChunk.class));
        verify(vectorStore, never()).add(anyList());
    }

    @Test
    @DisplayName("解析结果没有 metadata 时也能补上来源信息")
    void missingSourceMetadataIsTolerated() {
        DocumentProcessingServiceImpl spied = spy(service);
        doReturn(List.of(new Document("正文"))).when(spied).processFile(any(MultipartFile.class));

        assertThat(spied.processAndStore(file("x.txt", ""), "doc-5")).isEqualTo(1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> vectors = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(vectors.capture());
        Map<String, Object> meta = vectors.getValue().get(0).getMetadata();
        assertThat(meta)
                .containsEntry(DocumentProcessingServiceImpl.META_DOCUMENT_ID, "doc-5")
                .containsEntry(DocumentProcessingServiceImpl.META_CHUNK_INDEX, 0);
    }

    // ---------- 分支路由 ----------

    @Test
    @DisplayName("docx 走 Tika：内容按文本解析出来，并补上 filename 元数据")
    void officeBranchUsesTika() {
        // Tika 按内容而非扩展名识别，纯文本换个 docx 后缀也能解析，正好验证路由而不是真去造 OOXML
        MockMultipartFile docx = new MockMultipartFile(
                "file", "合同.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "甲方乙方".getBytes());

        List<Document> parsed = service.processFile(docx);

        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0).getText()).contains("甲方乙方");
        assertThat(parsed.get(0).getMetadata()).containsEntry("filename", "合同.docx");
    }

    @Test
    @DisplayName("pdf 走 PDFBox：空白页解析出来，且不抛异常")
    void pdfBranchUsesPdfBox() throws IOException {
        byte[] bytes;
        try (org.apache.pdfbox.pdmodel.PDDocument doc = new org.apache.pdfbox.pdmodel.PDDocument();
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            doc.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            doc.save(out);
            bytes = out.toByteArray();
        }
        MockMultipartFile pdf = new MockMultipartFile("file", "空白.pdf", "application/pdf", bytes);

        assertThat(service.processFile(pdf)).isNotNull();
    }

    @Test
    @DisplayName("坏 pdf：解析器抛异常而不是静默返回空，上传接口能看见失败")
    void brokenPdfFailsLoudly() {
        MockMultipartFile pdf = new MockMultipartFile("file", "坏文件.pdf", "application/pdf", "not a pdf".getBytes());

        assertThatThrownBy(() -> service.processFile(pdf)).isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("解析器返回空列表（不是空字符串）：直接返回 0，不落表")
    void emptyParseResultStoresNothing() {
        DocumentProcessingServiceImpl spied = spy(service);
        doReturn(List.of()).when(spied).processFile(any(MultipartFile.class));

        assertThat(spied.processAndStore(file("none.txt", ""), "doc-6")).isZero();
        verify(chunkMapper, never()).insert(any(DocumentChunk.class));
        verify(vectorStore, never()).add(anyList());
    }
}
