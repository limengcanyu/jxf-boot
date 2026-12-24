package org.asura.hazelcast.web.exception;

import com.hazelcast.core.HazelcastInstanceNotActiveException;
import org.asura.hazelcast.AsuraHazelcastApplication;
import org.asura.hazelcast.service.CounterService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 集群侧故障的出口。
 *
 * <p>Hazelcast 的异常层次是 {@code HazelcastException} 打底，成员掉线、实例已关闭、操作超时
 * 都从它派生。这些都不是"请求写错了"，而是"过一会儿重试可能就好"——必须回 503，
 * 并且让调用方能看出来是集群在恢复，而不是本服务有 bug。
 *
 * <p>用 {@code @MockitoBean} 把 {@link CounterService} 换掉，让自增必然抛
 * {@link HazelcastInstanceNotActiveException}：真去关一个 Hazelcast 实例代价太大，
 * 而且会连带影响同一个上下文里的集群视图接口。
 */
@SpringBootTest(classes = AsuraHazelcastApplication.class)
@AutoConfigureMockMvc
class ApiExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CounterService counterService;

    @Test
    @DisplayName("Hazelcast 不可用时自增回 503 中文信封，并带 Retry-After")
    void hazelcastFailureMapsTo503() throws Exception {
        given(counterService.increment(anyString()))
                .willThrow(new HazelcastInstanceNotActiveException("This HazelcastInstance is already shut down!"));

        mockMvc.perform(post("/api/counters/demo/increment"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.title").value("集群暂不可用"))
                .andExpect(jsonPath("$.detail").value("分布式缓存暂不可用，请稍后重试"))
                .andExpect(jsonPath("$.reason").value("HazelcastInstanceNotActiveException"));
    }

    @Test
    @DisplayName("415 分支给出可用 Content-Type，而不是一句英文 not supported")
    void unsupportedMediaTypeListsSupportedTypes() {
        // 这个模块的接口都没有 @RequestBody，HTTP 层打不出 415，只能直接喂给出口
        ApiExceptionHandler handler = new ApiExceptionHandler();
        HttpMediaTypeNotSupportedException ex =
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON));

        ResponseEntity<Object> response = handler.handleExceptionInternal(
                ex, null, new HttpHeaders(), HttpStatus.UNSUPPORTED_MEDIA_TYPE, null);

        assertThat(response.getStatusCode().value()).isEqualTo(415);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getTitle()).isEqualTo("不支持的请求类型");
        assertThat(problem.getDetail()).contains("text/plain").contains("application/json");
    }

    @Test
    @DisplayName("没单独识别过的异常按 4xx/5xx 分别给请求不合法与服务内部错误")
    void fallbackBranchSplitsByStatusFamily() {
        ApiExceptionHandler handler = new ApiExceptionHandler();

        ProblemDetail client = (ProblemDetail) handler
                .handleExceptionInternal(new IllegalArgumentException("x"), null, new HttpHeaders(), HttpStatus.BAD_REQUEST, null)
                .getBody();
        assertThat(client.getTitle()).isEqualTo("请求不合法");
        assertThat(client.getDetail()).isEqualTo("请求无法处理，请检查请求参数");

        ProblemDetail server = (ProblemDetail) handler
                .handleExceptionInternal(new IllegalStateException("y"), null, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, null)
                .getBody();
        assertThat(server.getTitle()).isEqualTo("服务内部错误");
        assertThat(server.getDetail()).isEqualTo("服务处理请求时发生内部错误");
    }

    @Test
    @DisplayName("406 才显式写 problem+json，其它分支不能顺手带这个头；上游传入的响应头必须原样带出")
    void onlyNotAcceptableForcesProblemJsonAndIncomingHeadersSurvive() {
        ApiExceptionHandler handler = new ApiExceptionHandler();
        HttpHeaders incoming = new HttpHeaders();
        incoming.set("X-Trace", "abc");
        incoming.set(HttpHeaders.RETRY_AFTER, "3");

        ResponseEntity<Object> notAcceptable = handler.handleExceptionInternal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                null, incoming, HttpStatus.NOT_ACCEPTABLE, null);
        assertThat(notAcceptable.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);

        ResponseEntity<Object> badRequest = handler.handleExceptionInternal(
                new IllegalArgumentException("x"), null, incoming, HttpStatus.BAD_REQUEST, null);
        assertThat(badRequest.getHeaders().getContentType()).isNull();
        assertThat(badRequest.getHeaders().getFirst("X-Trace")).isEqualTo("abc");
        assertThat(badRequest.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("3");
    }
}
