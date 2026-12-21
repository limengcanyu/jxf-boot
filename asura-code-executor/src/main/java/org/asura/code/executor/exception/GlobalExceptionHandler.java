package org.asura.code.executor.exception;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.asura.code.executor.dto.ResultDTO;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Locale;
import java.util.UUID;

/**
 * 全局异常处理器。
 *
 * <p>这里每一类异常都要同时定三件事：HTTP 状态码、响应体里的业务码、以及两者的关系。
 * 整改时的三条规矩：
 * <ol>
 *   <li><b>HTTP 状态码与 body 的 {@code code} 一致</b>。原来只有兜底标了状态码，其余全走 200，
 *       而"业务码自己带"的约定只覆盖了一部分路径：同一个接口，没传 {@code javaCode} 是 HTTP 400、
 *       源码为空是 HTTP 200 + body code 400——前端按 HTTP 分支会把失败当成功。</li>
 *   <li><b>错误响应必须显式 {@code application/json}</b>。返回 {@code ResultDTO} 而不指定内容类型时，
 *       错误响应自己要走一遍内容协商：{@code Accept: application/xml} 打 404/405 拿到的是**空 body**，
 *       {@code Accept: text/html} 拿到的是 Boot 的 Whitelabel HTML 页。</li>
 *   <li><b>兜底只回 requestId</b>，不把 {@code e.getMessage()} 送给调用方（类名、SQL、文件路径全在里面）。</li>
 * </ol>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 业务异常：业务码自己带，HTTP 状态码跟着它走。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ResultDTO<Void>> handleBusinessException(BusinessException e) {
        log.warn("业务异常：{}", e.getMessage());
        return json(statusOf(e.getCode()), ResultDTO.of(e.getCode(), e.getMessage(), null));
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ResultDTO<Void>> handleSecurityException(SecurityException e) {
        log.warn("安全异常：{}", e.getMessage());
        return json(HttpStatus.FORBIDDEN, ResultDTO.of(403, e.getMessage(), null));
    }

    /**
     * 上传超限。原来固定写"1MB"，而真正的上限在 {@code spring.servlet.multipart}，改配置文案就对不上
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ResultDTO<Void>> handleMaxUploadSizeExceededException(MaxUploadSizeExceededException e) {
        log.warn("文件大小超限：{}", e.getMessage());
        return json(HttpStatus.CONTENT_TOO_LARGE, ResultDTO.of(413, "上传文件超过大小限制", null));
    }

    /**
     * 缺必填参数。
     *
     * <p>不单独接住会掉进兜底变 500：`POST /api/java/execute/code` 不带 `javaCode`，
     * 调用方看到"系统内部错误 + requestId"，运维去翻日志才发现是自己传错了参数。</p>
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ResultDTO<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        log.warn("缺少请求参数：{}", e.getParameterName());
        return json(HttpStatus.BAD_REQUEST, ResultDTO.of(400, "缺少必要参数：" + e.getParameterName(), null));
    }

    /** 方法写错：404/405 属于调用方改 URL 就能解决的事，不该报成服务故障。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ResultDTO<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("请求方法不支持：{}", e.getMessage());
        return json(HttpStatus.METHOD_NOT_ALLOWED,
                ResultDTO.of(405, "请求方法不支持，该接口支持：" + e.getSupportedHttpMethods(), null));
    }

    /**
     * 请求体不是 multipart 却调了上传接口（例如 {@code curl -X POST -H 'Content-Type: application/json'}）。
     *
     * <p>整改前一律 400 并把框架英文原文 {@code Current request is not a multipart request}
     * 拼进 msg。按 RFC 9110，请求体格式不被接口接受是 415；只有"确实是 multipart 但 body 解析不了"
     * 才是 400——调用方要做的动作不同：换请求头 vs 重发完整请求体。
     */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ResultDTO<Void>> handleNotMultipart(MultipartException e, HttpServletRequest request) {
        String declared = declaredMediaType(request.getContentType());
        if (declared == null) {
            log.warn("上传接口收到没有 Content-Type 的请求");
            return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ResultDTO.of(415,
                    "该接口只接受 multipart/form-data（含 file 字段），请求没有指定 Content-Type", null));
        }
        if (!declared.startsWith("multipart/")) {
            log.warn("上传接口收到 {} 请求", declared);
            return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ResultDTO.of(415,
                    "该接口只接受 multipart/form-data（含 file 字段），收到的是：" + declared, null));
        }
        log.warn("multipart 请求体无法解析：{}", e.getMessage());
        return json(HttpStatus.BAD_REQUEST, ResultDTO.of(400,
                "multipart 请求体无法解析：请检查 boundary 是否完整、文件是否在上传途中被截断", null));
    }

    /**
     * 带 {@code consumes} 的接口被喂了别的类型。
     *
     * <p>上传接口的 multipart 解析在映射阶段就更早失败（走上面的 {@link MultipartException}），
     * 这条今天多半轮不到；留着是因为一旦有接口声明 {@code consumes = application/json}，
     * 不接它就会回 Boot 默认体，形状又和这里不一样。
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ResultDTO<Void>> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException e) {
        String supported = e.getSupportedMediaTypes().toString();
        log.warn("请求体类型不支持：{}，该接口只接受：{}", e.getContentType(), supported);
        return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ResultDTO.of(415, "请求体类型不支持：" + e.getContentType() + "，该接口只接受：" + supported, null));
    }

    /** multipart 请求里少了指定的 part（例如 `file` 字段没带）。 */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ResultDTO<Void>> handleMissingPart(MissingServletRequestPartException e) {
        log.warn("缺少上传字段：{}", e.getRequestPartName());
        return json(HttpStatus.BAD_REQUEST, ResultDTO.of(400, "缺少必要参数：" + e.getRequestPartName(), null));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ResultDTO<Void>> handleIllegalArgumentException(IllegalArgumentException e) {
        log.warn("参数异常：{}", e.getMessage());
        return json(HttpStatus.BAD_REQUEST, ResultDTO.of(400, e.getMessage(), null));
    }

    /**
     * 路径不存在。
     *
     * <p>这条分支不能少：执行接口挂了 {@code @ConditionalOnProperty}，开关关闭时
     * 这个路径压根没有映射，Spring 会抛 {@link NoResourceFoundException}（找静态资源失败了）。
     * 不单独接住，就会掉进下面的兜底变 500，正常"未开启"被报成服务器故障。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ResultDTO<Void>> handleNotFound(NoResourceFoundException e) {
        // getResourcePath() 返回的是去掉前导斜杠的形态（api/java/execute/code），
        // 直接拼给调用方会让人以为路径本来就长这样，这里补回来
        String path = e.getResourcePath();
        log.debug("路径不存在：{}", path);
        return json(HttpStatus.NOT_FOUND,
                ResultDTO.of(404, "接口不存在或未开启：" + (path.startsWith("/") ? path : "/" + path), null));
    }

    /**
     * Accept 满足不了：406。
     *
     * <p>这个模块只产出 JSON，客户端只收 XML 时连成功响应都写不出去，抛的正是这条异常；
     * 不接它就是"406 + 空 body"，调用方只看到状态码。
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ResultDTO<Void>> handleNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        String produced = e.getSupportedMediaTypes().isEmpty()
                ? "未知" : e.getSupportedMediaTypes().toString();
        log.warn("Accept 无法满足，该路径只产出：{}", produced);
        return json(HttpStatus.NOT_ACCEPTABLE, ResultDTO.of(406, "Accept 无法满足：该路径只产出 " + produced, null));
    }

    /**
     * 兜底：只回 requestId，不回异常消息。
     *
     * <p>收窄到 {@link RuntimeException}：Spring 的 404/405（继承 {@code ServletException}）
     * 不该被遮成"服务故障"，它们各自有专门的分支。</p>
     */
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ResultDTO<Void>> handleException(RuntimeException e) {
        String requestId = UUID.randomUUID().toString().replace("-", "");
        log.error("系统异常 requestId={}", requestId, e);
        return json(HttpStatus.INTERNAL_SERVER_ERROR, new ResultDTO<>(500,
                "系统内部错误，请凭 requestId 反馈给维护人员", null, requestId, System.currentTimeMillis()));
    }

    /** 业务码 → HTTP 状态码；认不出来的业务码按 500 处理，不悄悄回 200。 */
    static HttpStatus statusOf(int code) {
        HttpStatus status = HttpStatus.resolve(code);
        if (status == null || code < 400) {
            return HttpStatus.INTERNAL_SERVER_ERROR;
        }
        return status;
    }

    /** `multipart/form-data; boundary=xxx` → `multipart/form-data`；没带 Content-Type 时回 null。 */
    private static String declaredMediaType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String mediaType = semicolon < 0 ? contentType : contentType.substring(0, semicolon);
        return mediaType.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 显式 {@code application/json} 是这里的关键：{@code ResponseEntity} 上给了具体的 Content-Type
     * 之后，Spring 不再按请求的 {@code Accept} 重新协商，错误信封才一定能写出去。
     */
    private static ResponseEntity<ResultDTO<Void>> json(HttpStatus status, ResultDTO<Void> body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }
}