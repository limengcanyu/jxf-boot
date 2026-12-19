package org.asura.knife4j.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 统一响应信封。
 *
 * <p>信封是前后端唯一的契约，两个细节值得钉死：{@code ok} 出厂的 {@code success} 必须是 {@code true}
 * （字段默认值写反，失败体反而会被前端当成功），以及 {@code fail} 不携带 data
 * （带着上一次的数据返回错误码，前端会拿老数据继续渲染）。
 */
class ApiResultTest {

    @Test
    @DisplayName("ok：success 为 true、code 为 0、message 为「操作成功」、data 原样带回")
    void okWrapsData() {
        List<String> payload = List.of("a", "b");

        ApiResult<List<String>> result = ApiResult.ok(payload);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getCode()).isZero();
        assertThat(result.getMessage()).isEqualTo("操作成功");
        assertThat(result.getData()).isSameAs(payload);
    }

    @Test
    @DisplayName("fail：success 为 false，错误码与提示原样带回，data 为空")
    void failCarriesCodeAndMessage() {
        ApiResult<Void> result = ApiResult.fail(400, "参数没填好");

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getCode()).isEqualTo(400);
        assertThat(result.getMessage()).isEqualTo("参数没填好");
        assertThat(result.getData()).isNull();
    }

    @Test
    @DisplayName("新实例默认 success=true、code=0，其余为 null")
    void defaults() {
        ApiResult<String> result = new ApiResult<>();

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getCode()).isZero();
        assertThat(result.getMessage()).isNull();
        assertThat(result.getData()).isNull();
    }

    @Test
    @DisplayName("四个 setter 都能改到字段（Jackson 反序列化走的就是这条路径）")
    void settersMutateAllFields() {
        ApiResult<String> result = new ApiResult<>();
        result.setSuccess(false);
        result.setCode(500);
        result.setMessage("服务器内部错误");
        result.setData("payload");

        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getCode()).isEqualTo(500);
        assertThat(result.getMessage()).isEqualTo("服务器内部错误");
        assertThat(result.getData()).isEqualTo("payload");
    }

    @Test
    @DisplayName("ok 可以包 null 数据（无返回值的接口）")
    void okAllowsNullData() {
        ApiResult<Void> result = ApiResult.ok(null);

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getData()).isNull();
    }
}