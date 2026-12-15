package org.asura.mybatis.plus.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 请求头 → 操作人上下文。
 * <p>
 * 两条容易漏的：头里只有 id 时展示名要退化成 id（否则审计日志里姓名列全空）；
 * 链里抛异常也必须清 ThreadLocal，否则线程被复用时下一个请求会继承这个身份。
 */
class OperatorContextFilterTest {

    private final OperatorContextFilter filter = new OperatorContextFilter();

    @AfterEach
    void tearDown() {
        OperatorContext.clear();
    }

    @Test
    void readsOperatorFromHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "ops-1");
        request.addHeader("X-Operator-Name", "ops");
        AtomicReference<Operator> inside = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), chainCapturing(inside));

        assertThat(inside.get()).isEqualTo(new Operator("ops-1", "ops"));
        assertThat(OperatorContext.current()).isNull();
    }

    @Test
    void missingNameFallsBackToId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "ops-2");
        AtomicReference<Operator> inside = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), chainCapturing(inside));

        assertThat(inside.get()).isEqualTo(new Operator("ops-2", "ops-2"));
    }

    @Test
    void blankNameFallsBackToId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "ops-5");
        request.addHeader("X-Operator-Name", "   ");
        AtomicReference<Operator> inside = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), chainCapturing(inside));

        // "有头但全空白"和"没传头"要一样处理，否则审计里会出现一个空白姓名
        assertThat(inside.get()).isEqualTo(new Operator("ops-5", "ops-5"));
    }

    @Test
    void restoredChineseHeaderBecomesReadableName() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "ops-3");
        // 模拟容器按 ISO-8859-1 解头后的样子
        request.addHeader("X-Operator-Name",
                new String("测试员".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1));
        AtomicReference<Operator> inside = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), chainCapturing(inside));

        assertThat(inside.get().name()).isEqualTo("测试员");
    }

    @Test
    void blankIdLeavesContextEmpty() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "  ");
        AtomicReference<Operator> inside = new AtomicReference<>();

        filter.doFilter(request, new MockHttpServletResponse(), chainCapturing(inside));

        assertThat(inside.get()).isNull();
    }

    @Test
    void contextIsClearedEvenWhenChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Operator-Id", "ops-4");
        FilterChain failing = (req, res) -> {
            throw new ServletException("boom");
        };

        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), failing))
                .isInstanceOf(ServletException.class)
                .hasMessage("boom");
        assertThat(OperatorContext.current()).isNull();
    }

    private FilterChain chainCapturing(AtomicReference<Operator> inside) {
        return (req, res) -> inside.set(OperatorContext.current());
    }
}