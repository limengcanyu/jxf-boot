package org.asura.graphql.domain;

/** 书籍。价格以分为单位，避免浮点在金额上累积误差。 */
public record Book(String id, String title, String authorId, int year, int priceCents) {

    public Book {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("书籍 id 不能为空");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("书名不能为空");
        }
        if (authorId == null || authorId.isBlank()) {
            throw new IllegalArgumentException("authorId 不能为空");
        }
        if (year < 1000 || year > 2100) {
            throw new IllegalArgumentException("year 必须在 1000..2100 之间，收到 " + year);
        }
        if (priceCents <= 0) {
            throw new IllegalArgumentException("priceCents 必须大于 0，收到 " + priceCents);
        }
    }
}
