package org.asura.ddd.structure.shared.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 分页结果：拷贝入参、map 后分页元信息不变。 */
class PageResultTest {

    @Test
    void itemsAreCopiedSoLaterMutationDoesNotLeakIn() {
        List<String> source = new ArrayList<>(List.of("a"));

        PageResult<String> result = new PageResult<>(source, 1, 20, 1);
        source.add("b");

        assertThat(result.items()).containsExactly("a");
    }

    @Test
    void mapKeepsPageSizeAndTotal() {
        PageResult<String> result = new PageResult<>(List.of("a", "b"), 2, 5, 12);

        PageResult<Integer> mapped = result.map(String::length);

        assertThat(mapped.items()).containsExactly(1, 1);
        assertThat(mapped.page()).isEqualTo(2);
        assertThat(mapped.size()).isEqualTo(5);
        assertThat(mapped.total()).isEqualTo(12);
    }
}