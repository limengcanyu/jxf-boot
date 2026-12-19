package org.asura.ai.service;

import org.springframework.ai.document.Document;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 文档处理服务接口
 * 提供文档解析、处理和存储功能
 */
public interface DocumentProcessingService {

    /**
     * 处理上传的文件，提取文档内容
     * @param file 上传的文件
     * @return 处理后的文档列表
     */
    List<Document> processFile(MultipartFile file);

    /**
     * 解析文件、切块，并同时写 {@code document_chunks} 表与向量存储。
     *
     * @param file       上传的文件
     * @param documentId 文档主键，写进每个块以及向量库的 metadata，检索结果才能回溯到来源文档
     * @return 切出的块数
     */
    int processAndStore(MultipartFile file, String documentId);
}