package org.asura.logstash.web.exception;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 直接喂异常给出口，不走 HTTP。
 *
 * <p>{@code /printLog} 没有 {@code @RequestBody}，415 在 HTTP 层打不出来；
 * 5xx 与"未知 4xx"也没有现成的接口能触发。这些分支只能直接调。
 * 404/405/406 的真 HTTP 表现由 {@code LogstashControllerTest} 覆盖，两者都要留。
 */
class ApiExceptionHandlerTest {

	private final ApiExceptionHandler handler = new ApiExceptionHandler();

	@Test
	@DisplayName("业务抛的 ResponseStatusException：中文 reason 进 detail")
	void keepsBusinessReason() {
		ProblemDetail problem = call(new ResponseStatusException(HttpStatus.BAD_REQUEST, "count 必须在 1 ~ 1000 之间"),
				null, HttpStatus.BAD_REQUEST);

		assertThat(problem.getTitle()).isEqualTo("请求不合法");
		assertThat(problem.getDetail()).isEqualTo("count 必须在 1 ~ 1000 之间");
	}

	@Test
	@DisplayName("415：给出可用 Content-Type，而不是英文 not supported")
	void unsupportedMediaTypeListsSupported() {
		HttpMediaTypeNotSupportedException ex =
				new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON));

		ProblemDetail problem = call(ex, null, HttpStatus.UNSUPPORTED_MEDIA_TYPE);

		assertThat(problem.getTitle()).isEqualTo("不支持的请求类型");
		assertThat(problem.getDetail()).contains("text/plain").contains("application/json");
	}

	@Test
	@DisplayName("调用方给的自定义响应头必须原样透传（Retry-After 丢了，客户端只能立刻重试）")
	void passesThroughCallerHeaders() {
		HttpHeaders requestHeaders = new HttpHeaders();
		requestHeaders.set("Retry-After", "3");

		ResponseEntity<Object> response = handler.handleExceptionInternal(
				new IllegalStateException("x"), null, requestHeaders, HttpStatus.TOO_MANY_REQUESTS, null);

		assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("3");
	}

	@Test
	@DisplayName("406：显式声明 problem+json，否则内容协商已失败时响应体是空的")
	void notAcceptableSetsProblemJson() {
		HttpMediaTypeNotAcceptableException ex =
				new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON));

		ResponseEntity<Object> response = handler.handleExceptionInternal(
				ex, null, new HttpHeaders(), HttpStatus.NOT_ACCEPTABLE, null);

		assertThat(response.getStatusCode().value()).isEqualTo(406);
		assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
		ProblemDetail problem = (ProblemDetail) response.getBody();
		assertThat(problem.getTitle()).isEqualTo("不支持的响应类型");
		assertThat(problem.getDetail()).contains("application/json");
	}

	@Test
	@DisplayName("405 且框架没给出可用方法时写\"无\"，不留下一个 null")
	void methodWithoutSupportedList() {
		HttpRequestMethodNotSupportedException ex = new HttpRequestMethodNotSupportedException("GET");

		ProblemDetail problem = call(ex, null, HttpStatus.METHOD_NOT_ALLOWED);

		assertThat(problem.getDetail()).contains("GET").contains("无");
	}

	@Test
	@DisplayName("405 且给出可用方法时按字母序列出")
	void methodWithSupportedList() {
		HttpRequestMethodNotSupportedException ex = new HttpRequestMethodNotSupportedException(
				"DELETE", List.of("GET", "POST"));

		ProblemDetail problem = call(ex, null, HttpStatus.METHOD_NOT_ALLOWED);

		assertThat(problem.getDetail()).contains("DELETE").contains("GET").contains("POST");
	}

	@Test
	@DisplayName("参数类型不对：点名是哪个参数、收到什么值、要什么类型")
	void typeMismatchNamesParameterAndValue() {
		MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
				"abc", Integer.class, "count", null, new IllegalArgumentException("abc"));

		ProblemDetail problem = call(ex, null, HttpStatus.BAD_REQUEST);

		assertThat(problem.getTitle()).isEqualTo("请求不合法");
		assertThat(problem.getDetail()).contains("count").contains("abc").contains("Integer");
	}

	@Test
	@DisplayName("参数类型不对但框架没给目标类型时，不把 null 拼进文案")
	void typeMismatchWithoutRequiredType() {
		MethodArgumentTypeMismatchException ex = new MethodArgumentTypeMismatchException(
				"abc", null, "count", null, new IllegalArgumentException("abc"));

		ProblemDetail problem = call(ex, null, HttpStatus.BAD_REQUEST);

		assertThat(problem.getDetail()).contains("count").contains("正确类型").doesNotContain("null");
	}

	@Test
	@DisplayName("没有专门识别的 4xx：请求不合法；5xx：服务内部错误")
	void fallbackSplitsByStatusFamily() {
		ProblemDetail client = call(new IllegalArgumentException("x"), null, HttpStatus.BAD_REQUEST);
		assertThat(client.getTitle()).isEqualTo("请求不合法");
		assertThat(client.getDetail()).isEqualTo("请求无法处理，请检查请求参数");

		ProblemDetail server = call(new IllegalStateException("y"), null, HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(server.getTitle()).isEqualTo("服务内部错误");
		assertThat(server.getDetail()).isEqualTo("服务处理请求时发生内部错误");
	}

	@Test
	@DisplayName("已经是 ProblemDetail 的 body 直接复用，不重新造一个")
	void reusesExistingProblemDetail() {
		ProblemDetail given = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "原来的原因");

		ProblemDetail problem = call(new IllegalArgumentException("x"), given, HttpStatus.BAD_REQUEST);

		assertThat(problem).isSameAs(given);
	}

	@Test
	@DisplayName("headers 为 null 时不能 NPE，业务 detail 照样带出去")
	void toleratesNullHeaders() {
		ResponseEntity<Object> response = handler.handleExceptionInternal(
				new ResponseStatusException(HttpStatus.BAD_REQUEST, "count 必须在 1 ~ 1000 之间"),
				null, null, HttpStatus.BAD_REQUEST, null);

		assertThat(response.getStatusCode().value()).isEqualTo(400);
		assertThat(((ProblemDetail) response.getBody()).getDetail()).contains("count 必须在 1 ~ 1000 之间");
	}

	@Test
	@DisplayName("IllegalStateException 兜底成 500 中文信封")
	void illegalStateBecomesInternalError() {
		ResponseEntity<ProblemDetail> response = handler.handleIllegalState(new IllegalStateException("炸了"));

		assertThat(response.getStatusCode().value()).isEqualTo(500);
		ProblemDetail problem = response.getBody();
		assertThat(problem).isNotNull();
		assertThat(problem.getTitle()).isEqualTo("服务内部错误");
		assertThat(problem.getDetail()).isEqualTo("服务处理请求时发生内部错误");
	}

	private ProblemDetail call(Exception ex, Object body, HttpStatusCode status) {
		ResponseEntity<Object> response = handler.handleExceptionInternal(ex, body, new HttpHeaders(), status, null);
		assertThat(response.getStatusCode()).isEqualTo(status);
		assertThat(response.getBody()).isInstanceOf(ProblemDetail.class);
		return (ProblemDetail) response.getBody();
	}

}