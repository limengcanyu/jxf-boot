package org.asura.ai.alibaba.entity;

/**
 * 一次检索命中。
 *
 * @param id      文档 ID
 * @param content 原文
 * @param score   余弦相似度，1.0 表示完全一致，0 表示毫不相关
 */
public record VectorMatch(String id, String content, double score) {
}