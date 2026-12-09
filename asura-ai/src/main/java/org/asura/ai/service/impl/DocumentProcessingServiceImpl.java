package org.asura.ai.service.impl;

import jakarta.annotation.Resource;
import org.asura.ai.entity.DocumentChunk;
import org.asura.ai.mapper.DocumentChunkMapper;
import org.asura.ai.service.DocumentProcessingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 文档处理服务实现类。
 *
 * <p>职责是"解析 → 切块 → 双写"：切出来的每块既进 {@code document_chunks} 表（可审计、可重建索引），
 * 也进向量库（供检索）。两块内容必须一致，块的 id 就是表主键，检索命中后能凭 id 回到原文。
 */
@Service
public class DocumentProcessingServiceImpl implements DocumentProcessingService {

    private static final Logger logger = LoggerFactory.getLogger(DocumentProcessingServiceImpl.class);

    /** 单块目标长度（字符）。太小语义不完整，太大超出 embedding 窗口且噪声多。 */
    private static final int CHUNK_SIZE = 400;

    /** 相邻块的重叠长度，避免关键句正好被切断在两块之间 */
    private static final int CHUNK_OVERLAP = 80;

    /** 文档元数据里标记来源文档的键名，检索侧靠它回溯 */
    public static final String META_DOCUMENT_ID = "documentId";

    /** 文档元数据里标记块序号的键名 */
    public static final String META_CHUNK_INDEX = "chunkIndex";

    @Resource
    private VectorStore vectorStore;

    @Resource
    private DocumentChunkMapper documentChunkMapper;

    /**
     * 处理上传的文件，根据文件类型选择相应的解析器
     * @param file 上传的文件
     * @return 处理后的文档列表
     */
    @Override
    public List<Document> processFile(MultipartFile file) {
        String filename = file.getOriginalFilename();
        if (filename == null) {
            throw new IllegalArgumentException("文件名不能为空");
        }

        String extension = getFileExtension(filename).toLowerCase();

        try {
            ByteArrayResource resource = new ByteArrayResource(file.getBytes());

            return switch (extension) {
                case "pdf" -> processPdfFile(resource, filename);
                case "doc", "docx", "xls", "xlsx", "ppt", "pptx" -> processOfficeFile(resource, filename);
                default -> processTextFile(resource, filename);
            };
        } catch (IOException e) {
            logger.error("读取上传文件失败: {}", filename, e);
            throw new IllegalStateException("读取上传文件失败: " + filename, e);
        }
    }

    /**
     * 解析文件、切块，并同时写 {@code document_chunks} 表与向量存储。
     */
    @Override
    public int processAndStore(MultipartFile file, String documentId) {
        List<Document> parsed = processFile(file);
        if (parsed.isEmpty()) {
            logger.warn("文件解析后没有任何内容: {}", file.getOriginalFilename());
            return 0;
        }

        List<DocumentChunk> rows = new ArrayList<>();
        List<Document> vectorDocs = new ArrayList<>();
        int index = 0;
        for (Document source : parsed) {
            String text = source.getText();
            if (text == null || text.isBlank()) {
                continue;
            }
            for (String piece : split(text)) {
                DocumentChunk chunk = new DocumentChunk();
                chunk.setId(UUID.randomUUID().toString());
                chunk.setDocumentId(documentId);
                chunk.setChunkIndex(index);
                chunk.setContent(piece);
                chunk.setCreatedAt(LocalDateTime.now());
                rows.add(chunk);

                Map<String, Object> metadata = source.getMetadata() == null
                        ? new HashMap<>() : new HashMap<>(source.getMetadata());
                metadata.put(META_DOCUMENT_ID, documentId);
                metadata.put(META_CHUNK_INDEX, index);
                // 用表主键做向量库里的文档 id：检索命中后可以按 id 精确回查原文
                vectorDocs.add(new Document(chunk.getId(), piece, metadata));
                index++;
            }
        }

        if (rows.isEmpty()) {
            return 0;
        }
        rows.forEach(documentChunkMapper::insert);
        vectorStore.add(vectorDocs);
        logger.info("文档 {} 切出 {} 块，已写入 chunk 表与向量库", documentId, index);
        return index;
    }

    /**
     * 按 {@link #CHUNK_SIZE} 切块，带 {@link #CHUNK_OVERLAP} 重叠。
     * 优先在换行处断开，找不到再硬切——中文长段落没有空格，只能靠字符下标。
     */
    List<String> split(String text) {
        List<String> chunks = new ArrayList<>();
        String normalized = text.trim();
        int start = 0;
        while (start < normalized.length()) {
            int end = Math.min(start + CHUNK_SIZE, normalized.length());
            if (end < normalized.length()) {
                int lastBreak = normalized.lastIndexOf('\n', end);
                if (lastBreak > start + CHUNK_SIZE / 2) {
                    end = lastBreak;
                }
            }
            chunks.add(normalized.substring(start, end).trim());
            if (end >= normalized.length()) {
                break;
            }
            start = Math.max(end - CHUNK_OVERLAP, start + 1);
        }
        return chunks;
    }

    private List<Document> processPdfFile(ByteArrayResource resource, String filename) {
        PdfDocumentReaderConfig config = PdfDocumentReaderConfig.builder().build();
        PagePdfDocumentReader reader = new PagePdfDocumentReader(resource, config);
        return reader.get().stream()
                .filter(doc -> doc.getText() != null)
                .map(doc -> new Document(doc.getText(), addFilenameToMetadata(doc.getMetadata(), filename)))
                .toList();
    }

    private List<Document> processOfficeFile(ByteArrayResource resource, String filename) {
        TikaDocumentReader reader = new TikaDocumentReader(resource);
        return reader.get().stream()
                .filter(doc -> doc.getText() != null)
                .map(doc -> new Document(doc.getText(), addFilenameToMetadata(doc.getMetadata(), filename)))
                .toList();
    }

    private List<Document> processTextFile(ByteArrayResource resource, String filename) {
        // 指定 UTF-8：默认字符集在不同平台不同，Windows 上会把中文读成乱码
        String content = new String(resource.getByteArray(), StandardCharsets.UTF_8);
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("filename", filename);
        return List.of(new Document(content, metadata));
    }

    private Map<String, Object> addFilenameToMetadata(Map<String, Object> metadata, String filename) {
        Map<String, Object> newMetadata = metadata != null ? new HashMap<>(metadata) : new HashMap<>();
        newMetadata.put("filename", filename);
        return newMetadata;
    }

    private String getFileExtension(String filename) {
        int lastDotIndex = filename.lastIndexOf('.');
        if (lastDotIndex == -1) {
            return "";
        }
        return filename.substring(lastDotIndex + 1);
    }
}
