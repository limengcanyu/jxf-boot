package org.asura.i18n.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Result} 是不可变 record，两个静态工厂各建各的，没有别的入口。
 */
class ResultTest {

    @Test
    @DisplayName("success 固定 200 + success 文案，data 原样带出")
    void successBuildsOkResult() {
        Result<String> result = Result.success("hello");

        assertThat(result.code()).isEqualTo(200);
        assertThat(result.msg()).isEqualTo("success");
        assertThat(result.data()).isEqualTo("hello");
    }

    @Test
    @DisplayName("error 只带 code 与文案，data 为 null")
    void errorCarriesCodeAndMessage() {
        Result<List<String>> result = Result.error(409, "冲突");

        assertThat(result.code()).isEqualTo(409);
        assertThat(result.msg()).isEqualTo("冲突");
        assertThat(result.data()).isNull();
    }

}