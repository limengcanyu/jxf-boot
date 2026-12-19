package org.asura.graphql.controller.dto;

/** 对应 schema 里的 {@code input AddBookInput}。字段名必须与 schema 一致，否则绑定不到。 */
public record AddBookInput(String title, String authorId, int year, int priceCents) {
}
