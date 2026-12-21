package org.asura.mybatisplus.druid.dynamic.datasource.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 信封工厂本身的约定：中文标题、problem+json、过滤器与处理器逐字段同形。
 */
class ProblemsTest {

    @Test
    @DisplayName("常见状态码都有中文标题，冷门的退回标准 reason phrase")
    void titlesAreChinese() {
        Map<HttpStatus, String> expected = Map.ofEntries(
                Map.entry(HttpStatus.BAD_REQUEST, "请求有误"),
                Map.entry(HttpStatus.UNAUTHORIZED, "未认证"),
                Map.entry(HttpStatus.FORBIDDEN, "无权限"),
                Map.entry(HttpStatus.NOT_FOUND, "资源不存在"),
                Map.entry(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持"),
                Map.entry(HttpStatus.NOT_ACCEPTABLE, "无法产出客户端要求的格式"),
                Map.entry(HttpStatus.CONFLICT, "资源已存在"),
                Map.entry(HttpStatus.CONTENT_TOO_LARGE, "请求体过大"),
                Map.entry(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求体类型不支持"),
                Map.entry(HttpStatus.UNPROCESSABLE_CONTENT, "请求语义有误"),
                Map.entry(HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁"),
                Map.entry(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误"),
                Map.entry(HttpStatus.SERVICE_UNAVAILABLE, "服务不可用"));

        expected.forEach((status, title) -> assertThat(Problems.titleOf(status))
                .as("%s 的标题", status.value()).isEqualTo(title));
    }

    @Test
    @DisplayName("type 显式写成 about:blank，不能留 null 给序列化层")
    void typeIsNeverNull() {
        ProblemDetail problem = Problems.of(HttpStatus.NOT_FOUND, "没有", "/api/nope");

        assertThat(problem.getType()).hasToString("about:blank");
        assertThat(problem.getInstance()).hasToString("/api/nope");
    }

    @Test
    @DisplayName("过滤器写的错误体：字段名与顺序和 ProblemDetail 一致，附加字段也带上")
    void writesSameShapeAsHandler() throws Exception {
        ProblemDetail problem = Problems.of(HttpStatus.METHOD_NOT_ALLOWED, "只支持 GET", "/api/tenants");
        problem.setProperty("supported", java.util.List.of("GET"));

        MockHttpServletResponse response = new MockHttpServletResponse();
        Problems.write(response, problem);

        assertThat(response.getStatus()).isEqualTo(405);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON + ";charset=UTF-8");
        assertThat(response.getContentAsString())
                .startsWith("{\"type\":\"about:blank\",\"title\":\"请求方法不支持\",\"status\":405,")
                .contains("\"detail\":\"只支持 GET\"")
                .contains("\"instance\":\"/api/tenants\"")
                .contains("\"supported\":[\"GET\"]");
    }

    @Test
    @DisplayName("没有 instance、没有附加字段时不写空壳字段")
    void skipsAbsentFields() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        Problems.write(response, Problems.of(HttpStatus.BAD_REQUEST, "缺东西", null));

        assertThat(response.getContentAsString()).doesNotContain("instance").doesNotContain("supported");
    }
}