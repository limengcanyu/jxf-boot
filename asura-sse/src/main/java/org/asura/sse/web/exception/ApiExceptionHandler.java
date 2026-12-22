package org.asura.sse.web.exception;

import org.asura.sse.exception.ClientNotFoundException;
import org.asura.sse.exception.OrderNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 错误响应（RFC 9457）。
 * <p>
 * 刻意<b>没有</b> {@code @ExceptionHandler(Exception.class)} 兜底：那会把框架的 400（缺参数、
 * 坏 JSON、方法不支持）统统变成 500，还会把内部异常消息直接回给客户端。
 * 框架异常交给父类，业务异常在这里翻译，真正的未知错误留给容器的默认处理与日志。
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleOrderNotFound(OrderNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("订单不存在");
        return problem;
    }

    @ExceptionHandler(ClientNotFoundException.class)
    public ProblemDetail handleClientNotFound(ClientNotFoundException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problem.setTitle("客户端不在线");
        return problem;
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求参数校验未通过");
        problem.setTitle("参数校验失败");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .toList());
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                   HttpHeaders headers,
                                                                   HttpStatusCode status,
                                                                   WebRequest request) {
        // 枚举写错（如 status=SHIPPING）也走这里：Jackson 3 直接拒，不会静默变成 null
        log.debug("请求体无法解析：{}", ex.getMessage());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "请求体无法解析，请检查 JSON 格式与枚举取值");
        problem.setTitle("请求体格式错误");
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    /**
     * 框架自己的 4xx 也走同一套言：父类默认把框架措辞原样塞进 {@code detail}。
     *
     * <p>改前实测（真端口 8103）：
     * <pre>
     * GET  /api/nope                       → {"detail":"No static resource api/nope.","title":"Not Found"}
     * PUT  /api/events/stats               → {"detail":"Method 'PUT' is not supported.","title":"Method Not Allowed"}
     * POST /api/orders/x/status (text/plain)→ {"detail":"Content-Type 'text/plain;charset=UTF-8' is not supported.","title":"Unsupported Media Type"}
     * GET  /api/events/x (Accept: json)    → {"detail":"Acceptable representations: [text/event-stream].","title":"Not Acceptable"}
     * GET  ... (Last-Event-ID: abc)        → {"detail":"Failed to convert 'Last-Event-ID' with value: 'abc'","title":"Bad Request"}
     * </pre>
     * 而模块自己的业务错误全是中文（「订单不存在」「参数校验失败」）。同一个接口两种语言、
     * 还带着框架内部措辞与类名，前端按 {@code title} 弹提示就得维护两套。这里统一成中文，
     * <b>原始异常只进日志</b>——父类那份 {@code detail} 是框架消息，不是给调用方看的文案。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detailOf(ex));
        problem.setTitle(titleOf(ex));
        return ResponseEntity.status(status).headers(headers).body(problem);
    }

    private static String titleOf(Exception ex) {
        if (ex instanceof NoResourceFoundException) {
            return "资源不存在";
        }
        if (ex instanceof HttpRequestMethodNotSupportedException) {
            return "请求方法不支持";
        }
        if (ex instanceof HttpMediaTypeNotSupportedException) {
            return "请求内容类型不支持";
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException) {
            return "无法按 Accept 返回";
        }
        if (ex instanceof MethodArgumentTypeMismatchException) {
            return "参数类型错误";
        }
        if (ex instanceof MissingServletRequestParameterException) {
            return "缺少请求参数";
        }
        return "请求不合法";
    }

    /** 每条都给"调用方要改什么"，不回退到框架那句英文。 */
    private static String detailOf(Exception ex) {
        if (ex instanceof NoResourceFoundException notFound) {
            String path = notFound.getResourcePath();
            // getResourcePath() 不带前导斜杠（实测 "api/nope"），补一个才是能直接点的路径
            return "资源不存在：" + (path.isBlank() ? "" : (path.startsWith("/") ? path : "/" + path));
        }
        if (ex instanceof HttpRequestMethodNotSupportedException method) {
            return "请求方法不支持：" + method.getMethod()
                    + "，该路径支持：" + method.getSupportedHttpMethods();
        }
        if (ex instanceof HttpMediaTypeNotSupportedException mediaType) {
            return "不支持的请求内容类型：" + mediaType.getContentType()
                    + "，该接口只接受：" + mediaType.getSupportedMediaTypes();
        }
        if (ex instanceof HttpMediaTypeNotAcceptableException accept) {
            return "无法按 Accept 指定的类型返回，该接口只产出：" + accept.getSupportedMediaTypes();
        }
        if (ex instanceof MethodArgumentTypeMismatchException mismatch) {
            Class<?> required = mismatch.getRequiredType();
            return "参数 " + mismatch.getName() + " 的值无法解析为 "
                    + (required == null ? "合法值" : required.getSimpleName()) + "：" + mismatch.getValue();
        }
        if (ex instanceof MissingServletRequestParameterException missing) {
            return "缺少必要参数：" + missing.getParameterName();
        }
        log.debug("框架异常没有专属文案，用通用措辞：{}", ex.getMessage());
        return "请求不合法，请检查路径、方法与请求头";
    }
}