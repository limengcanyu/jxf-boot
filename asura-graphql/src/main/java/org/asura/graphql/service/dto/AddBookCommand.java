package org.asura.graphql.service.dto;

/** 新增图书的入参。GraphQL 的 input 对象在服务层前先转成这个，避免服务层依赖 schema 类型。 */
public record AddBookCommand(String title, String authorId, int year, int priceCents) {
}
