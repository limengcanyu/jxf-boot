package org.asura.log.trace;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.asura.common.util.UlidGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * traceId 贯穿：生成规则、上游透传、响应回写、<b>清理</b>。
 *
 * <p>放在通用库里的组件最容易漏测的就是"异常路径也要清理 MDC"——线程池复用下，
 * 漏清理等于把上一个请求的 traceId 借给下一个请求，日志串号极难排查。
 */
class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    @DisplayName("没有上游 traceId 时生成 ULID，并写回响应头")
    void generatesUlidWhenAbsent() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> seen = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> seen.set(MDC.get(TraceIdFilter.TRACE_ID)));

        assertThat(seen.get()).isNotNull();
        assertThat(UlidGenerator.isValid(seen.get())).isTrue();
        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo(seen.get());
        assertThat(MDC.get(TraceIdFilter.TRACE_ID)).isNull();
    }

    @Test
    @DisplayName("上游带了 traceId（网关透传）就沿用，不重新生成")
    void reusesUpstreamTraceId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "upstream-abc");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) ->
                assertThat(MDC.get(TraceIdFilter.TRACE_ID)).isEqualTo("upstream-abc"));

        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo("upstream-abc");
    }

    @Test
    @DisplayName("上游 traceId 是空白 → 当没传，重新生成")
    void blankUpstreamTreatedAsAbsent() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "   ");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            String traceId = MDC.get(TraceIdFilter.TRACE_ID);
            assertThat(traceId).isNotBlank().isNotEqualTo("   ");
            assertThat(UlidGenerator.isValid(traceId)).isTrue();
        });
    }

    @Test
    @DisplayName("下游抛异常也必须清 MDC（否则线程被复用时会串号）")
    void clearsMdcWhenChainThrows() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();

        try {
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
                throw new IllegalStateException("boom");
            });
        } catch (IllegalStateException expected) {
            // 过滤器不吞异常
        }

        assertThat(MDC.get(TraceIdFilter.TRACE_ID)).isNull();
    }

    @Test
    @DisplayName("每个请求分配不同的 traceId")
    void generatesDistinctIds() throws Exception {
        MockHttpServletResponse first = new MockHttpServletResponse();
        MockHttpServletResponse second = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), first, (req, res) -> { });
        filter.doFilter(new MockHttpServletRequest(), second, (req, res) -> { });

        assertThat(first.getHeader(TraceIdFilter.TRACE_ID_HEADER))
                .isNotEqualTo(second.getHeader(TraceIdFilter.TRACE_ID_HEADER));
    }
    @Test
    @DisplayName("超长或含非法字符的上游 traceId 不采用，重新生成——它要进每一条日志")
    void unsafeUpstreamTraceIdIsReplaced() throws Exception {
        String oversized = "a".repeat(TraceIdFilter.MAX_TRACE_ID_LENGTH + 1);
        String withSpace = "abc def";
        String withPipe = "abc|def";
        String withTab = "abc\tdef";

        for (String bad : new String[] {oversized, withSpace, withPipe, withTab}) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader(TraceIdFilter.TRACE_ID_HEADER, bad);
            MockHttpServletResponse response = new MockHttpServletResponse();

            java.util.concurrent.atomic.AtomicReference<String> seen = new java.util.concurrent.atomic.AtomicReference<>();
            filter.doFilter(request, response, (req, res) -> seen.set(MDC.get(TraceIdFilter.TRACE_ID)));

            assertThat(seen.get()).as("上游值 %s 不该被沿用", bad).isNotEqualTo(bad);
            assertThat(UlidGenerator.isValid(seen.get())).isTrue();
            assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo(seen.get());
        }
    }

    @Test
    @DisplayName("长度刚好到上限、字符集合法的上游 traceId 仍然沿用")
    void traceIdAtLengthLimitIsReused() throws Exception {
        String atLimit = "a".repeat(TraceIdFilter.MAX_TRACE_ID_LENGTH);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, atLimit);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) ->
                assertThat(MDC.get(TraceIdFilter.TRACE_ID)).isEqualTo(atLimit));
    }

}