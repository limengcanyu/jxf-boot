package org.asura.basic.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 统一响应体：三组演示共用同一个形状，改这里等于改全部接口契约。
 */
class ApiResultTest {

    @Test
    @DisplayName("成功：code 固定 200，msg 固定「操作成功」，data 原样带回")
    void ok() {
        ApiResult<String> result = ApiResult.ok("payload");

        assertThat(result.code()).isEqualTo(200);
        assertThat(result.msg()).isEqualTo("操作成功");
        assertThat(result.data()).isEqualTo("payload");
    }

    @Test
    @DisplayName("成功且无数据：data 是 null，而不是空字符串")
    void okWithoutData() {
        assertThat(ApiResult.ok(null).data()).isNull();
    }

    @Test
    @DisplayName("失败：code 由调用方给，必须与 HTTP 状态码成对出现，data 恒为 null")
    void fail() {
        ApiResult<Void> result = ApiResult.fail(404, "接口不存在");

        assertThat(result.code()).isEqualTo(404);
        assertThat(result.msg()).isEqualTo("接口不存在");
        assertThat(result.data()).isNull();
    }
}