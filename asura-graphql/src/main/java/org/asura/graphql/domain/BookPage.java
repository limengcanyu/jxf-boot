package org.asura.graphql.domain;

import java.util.List;

/**
 * 一页书。
 *
 * <p>带上 {@code total}/{@code page}/{@code size} 而不是只返回 list：
 * 客户端要画分页器就需要总数，否则只能反复试探到空页。
 */
public record BookPage(List<Book> items, int total, int page, int size) {

    public BookPage {
        items = List.copyOf(items);
    }
}
