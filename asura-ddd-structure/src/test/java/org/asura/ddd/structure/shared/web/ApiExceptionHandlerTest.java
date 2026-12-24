package org.asura.ddd.structure.shared.web;

import org.asura.ddd.structure.inventory.domain.exception.InsufficientStockException;
import org.asura.ddd.structure.order.domain.exception.IllegalOrderTransitionException;
import org.asura.ddd.structure.order.domain.model.OrderStatus;
import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.asura.ddd.structure.shared.exception.ConflictException;
import org.asura.ddd.structure.shared.exception.DomainException;
import org.asura.ddd.structure.shared.exception.ResourceNotFoundException;
import org.asura.ddd.structure.user.domain.exception.DuplicateAccountException;
import org.asura.ddd.structure.user.domain.exception.UserNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 异常到 HTTP 状态码的映射。
 * <p>
 * 配置表里写错一个状态码，前端就得跟着改一遍拦截逻辑，所以这里逐个钉死。
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void notFoundMapsTo404() {
        ProblemDetail problem = handler.handleNotFound(new ResourceNotFoundException("订单不存在：o1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
        assertThat(problem.getDetail()).isEqualTo("订单不存在：o1");
    }

    @Test
    void conflictMapsTo409() {
        ProblemDetail problem = handler.handleConflict(new ConflictException("版本已过期"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.CONFLICT.value());
        assertThat(problem.getTitle()).isEqualTo("请求与当前状态冲突");
    }

    /**
     * 三个 409 的标题必须各不相同。
     *
     * <p>改前它们共用一个"当前状态不允许该操作"，于是库存不足的响应变成
     * {@code {"title":"当前状态不允许该操作","detail":"商品 p2 库存不足：需要 1，可用 0"}}——
     * 标题和 detail 说的是两件事，前端按 title 做提示时会把"没货了"显示成"订单状态不对"。
     */
    @Test
    void everyConflictSubtypeCarriesItsOwnTitle() {
        ProblemDetail stock = handler.handleConflict(
                new InsufficientStockException("p2", 1, 0));
        ProblemDetail duplicate = handler.handleConflict(
                new DuplicateAccountException("用户名", "alice"));
        ProblemDetail transition = handler.handleConflict(
                new IllegalOrderTransitionException(OrderStatus.SHIPPED, OrderStatus.CANCELLED));

        assertThat(stock.getTitle()).isEqualTo("库存不足");
        assertThat(duplicate.getTitle()).isEqualTo("资源已存在");
        assertThat(transition.getTitle()).isEqualTo("当前状态不允许该操作");
        assertThat(List.of(stock.getTitle(), duplicate.getTitle(), transition.getTitle()))
                .doesNotHaveDuplicates();
    }

    /**
     * 框架 4xx 的文案由这里决定。
     *
     * <p>改前实测：404 的 detail 是 {@code "No static resource api/nope."}、405 是
     * {@code "Method 'PUT' is not supported."}、415 是 {@code "Content-Type 'text/plain;charset=UTF-8'
     * is not supported."}，标题全是英文 reason phrase。业务错误中文、框架错误英文，
     * 同一个服务两套语言。
     */
    @Test
    void frameworkClientErrorsUseChineseTitlesAndDetails() {
        ProblemDetail notFound = internal(new NoResourceFoundException(HttpMethod.GET, "/api/nope", "api/nope"),
                HttpStatus.NOT_FOUND);
        ProblemDetail methodNotAllowed = internal(new HttpRequestMethodNotSupportedException("PUT", List.of("GET")),
                HttpStatus.METHOD_NOT_ALLOWED);
        ProblemDetail unsupported = internal(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        ProblemDetail notAcceptable = internal(
                new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON)),
                HttpStatus.NOT_ACCEPTABLE);

        assertThat(notFound.getTitle()).isEqualTo("资源不存在");
        assertThat(notFound.getDetail()).isEqualTo("接口不存在：api/nope");
        assertThat(methodNotAllowed.getTitle()).isEqualTo("请求方法不支持");
        assertThat(methodNotAllowed.getDetail()).isEqualTo("该接口不支持 PUT 方法");
        assertThat(unsupported.getTitle()).isEqualTo("请求体类型不支持");
        assertThat(unsupported.getDetail()).isEqualTo("不支持的请求体类型：text/plain");
        assertThat(notAcceptable.getTitle()).isEqualTo("响应类型不可接受");
        // 没列举到的框架 4xx 走兜底文案，同样不能回英文 reason phrase
        ProblemDetail missingParam = internal(
                new MissingServletRequestParameterException("page", "int"), HttpStatus.BAD_REQUEST);
        assertThat(missingParam.getTitle()).isEqualTo("请求不合法");
        assertThat(missingParam.getDetail()).isEqualTo("请求不合法");
        // 一条兜底：任何没列举到的框架异常也不能回英文 reason phrase
        assertThat(List.of(notFound, methodNotAllowed, unsupported, notAcceptable))
                .allSatisfy(problem -> assertThat(problem.getTitle()).doesNotContain("Not Found", "Not Allowed"));
    }

    @Test
    void badRequestExceptionCarriesItsTitle() {
        // 领域层抛 400 时标题来自异常自己：返回空串会让前端只看到一段没有标题的错误
        assertThat(new org.asura.ddd.structure.shared.exception.BadRequestException("x").title())
                .isEqualTo("请求不合法");
    }

    private ProblemDetail internal(Exception ex, HttpStatus status) {
        return (ProblemDetail) handler.handleExceptionInternal(ex, null, new HttpHeaders(), status, request()).getBody();
    }

    @Test
    void badRequestMapsTo400() {
        ProblemDetail problem = handler.handleBadRequest(new BadRequestException("数量必须为正数：0"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getDetail()).isEqualTo("数量必须为正数：0");
    }

    @Test
    void otherDomainExceptionsMapTo422() {
        // 用匿名子类：具体异常各有各的标题，这条只验"没被专门映射的领域异常落到 422 + 兜底标题"
        ProblemDetail problem = handler.handleDomain(new DomainException("这条业务规则不允许") {
        });

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT.value());
        assertThat(problem.getTitle()).isEqualTo("业务规则拒绝");
        assertThat(problem.getDetail()).isEqualTo("这条业务规则不允许");
    }

    @Test
    void concreteNotFoundSubtypeKeepsResourceNotFoundTitle() {
        ProblemDetail problem = handler.handleNotFound(new UserNotFoundException("u1"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        assertThat(problem.getTitle()).isEqualTo("资源不存在");
    }

    @Test
    void validationErrorsAreListedFieldByField() {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "username", "用户名不能为空"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(null, binding);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(ex, new HttpHeaders(),
                HttpStatus.BAD_REQUEST, request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("参数校验失败");
        assertThat(problem.getProperties()).containsEntry("errors", List.of("username: 用户名不能为空"));
    }

    @Test
    void unreadableBodyMapsTo400() {
        HttpMessageNotReadableException ex = new HttpMessageNotReadableException("bad json", emptyBody());

        ResponseEntity<Object> response = handler.handleHttpMessageNotReadable(ex, new HttpHeaders(),
                HttpStatus.BAD_REQUEST, request());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem).isNotNull();
        assertThat(problem.getTitle()).isEqualTo("请求体格式错误");
    }

    private static ServletWebRequest request() {
        return new ServletWebRequest(new MockHttpServletRequest());
    }

    private static HttpInputMessage emptyBody() {
        return new HttpInputMessage() {
            @Override
            public InputStream getBody() {
                return new ByteArrayInputStream(new byte[0]);
            }

            @Override
            public HttpHeaders getHeaders() {
                return new HttpHeaders();
            }
        };
    }
}