package org.asura.ai.dto;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分页响应。
 *
 * <p>没有无参构造器与 setter 时，Jackson 反序列化会直接失败——而这两个入口
 * （默认构造 + setter）在业务代码里从来不会被调用，只有 JSON 框架会用，
 * 所以单靠业务测试永远覆盖不到，必须显式钉住。</p>
 */
class PageResponseTest {

    @Test
    @DisplayName("无参构造：content 是空列表而不是 null（前端 length 判断不会炸）")
    void defaultConstructorGivesEmptyList() {
        PageResponse<String> page = new PageResponse<>();

        assertThat(page.getContent()).isNotNull().isEmpty();
        assertThat(page.getTotalElements()).isZero();
        assertThat(page.getTotalPages()).isZero();
    }

    @Test
    @DisplayName("4 参构造：总页数向上取整；pageSize 为 0 时给 0 而不是除零")
    void constructorComputesTotalPages() {
        assertThat(new PageResponse<>(List.of("a"), 10, 0, 3).getTotalPages()).isEqualTo(4);
        assertThat(new PageResponse<>(List.of("a"), 9, 0, 3).getTotalPages()).isEqualTo(3);
        assertThat(new PageResponse<>(List.of("a"), 10, 0, 0).getTotalPages()).isZero();
        // content 传 null 时兜底成空列表，避免 getContent() 返回 null
        assertThat(new PageResponse<String>(null, 0, 0, 10).getContent()).isEmpty();
    }

    @Test
    @DisplayName("setter 全部可写回读（Jackson 反序列化走的就是这条路径）")
    void settersRoundTrip() {
        PageResponse<String> page = new PageResponse<>();
        page.setContent(new ArrayList<>(List.of("x")));
        page.setTotalElements(21L);
        page.setTotalPages(3);
        page.setPageNumber(2);
        page.setPageSize(10);

        assertThat(page.getContent()).containsExactly("x");
        assertThat(page.getTotalElements()).isEqualTo(21L);
        assertThat(page.getTotalPages()).isEqualTo(3);
        assertThat(page.getPageNumber()).isEqualTo(2);
        assertThat(page.getPageSize()).isEqualTo(10);
    }
}