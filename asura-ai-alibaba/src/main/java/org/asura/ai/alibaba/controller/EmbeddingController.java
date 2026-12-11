package org.asura.ai.alibaba.controller;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.EmbeddingRequest;
import org.asura.ai.alibaba.dto.request.StoreEmbeddingsRequest;
import org.asura.ai.alibaba.dto.response.EmbeddingResponse;
import org.asura.ai.alibaba.dto.response.SearchResponse;
import org.asura.ai.alibaba.dto.response.StoreEmbeddingsResponse;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.service.EmbeddingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 向量接口。
 *
 * <p>两处修复：
 * <ul>
 *   <li>{@code /store} 原来收 {@code Map<String, Object>} 再强转，缺字段直接 NPE 500；
 *       换成 DTO + {@code @Valid}，缺 texts 是 400；</li>
 *   <li>{@code /search} 的响应带上 {@code score}，并把 {@code namespace} 暴露出来。</li>
 * </ul>
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/embedding")
public class EmbeddingController {

    private final EmbeddingService embeddingService;

    public EmbeddingController(EmbeddingService embeddingService) {
        this.embeddingService = embeddingService;
    }

    /**
     * 生成向量。
     *
     * @param request 请求
     * @return 向量
     */
    @PostMapping
    public EmbeddingResponse generate(@Valid @RequestBody EmbeddingRequest request) {
        log.debug("收到向量生成请求: {} 条", request.texts().size());
        return embeddingService.generateEmbeddings(request);
    }

    /**
     * 写入向量库。
     *
     * @param request 请求
     * @return 写入结果
     */
    @PostMapping("/store")
    public StoreEmbeddingsResponse store(@Valid @RequestBody StoreEmbeddingsRequest request) {
        int count = embeddingService.storeEmbeddings(request.texts(), request.namespace());
        log.debug("写入向量库: {} 条, namespace={}", count, request.namespace());
        return new StoreEmbeddingsResponse(count, request.namespace());
    }

    /**
     * 相似度检索。
     *
     * @param query     查询文本
     * @param topK      返回条数，1~20
     * @param namespace 命名空间
     * @return 命中列表
     */
    @GetMapping("/search")
    public SearchResponse search(@RequestParam String query,
                                 @RequestParam(defaultValue = "5")
                                 @Min(value = 1, message = "topK 至少为 1")
                                 @Max(value = 20, message = "topK 最多为 20") int topK,
                                 @RequestParam(defaultValue = StoreEmbeddingsRequest.DEFAULT_NAMESPACE)
                                 String namespace) {
        List<VectorMatch> matches = embeddingService.searchEmbeddings(query, topK, namespace);
        List<SearchResponse.Hit> hits = matches.stream()
                .map(match -> new SearchResponse.Hit(match.id(), match.content(), match.score()))
                .toList();
        log.debug("检索 '{}': topK={}, 命中 {} 条", query, topK, hits.size());
        return new SearchResponse(query, topK, hits.size(), hits);
    }
}
