package org.asura.mybatisplus.druid.dynamic.datasource.web;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 全模块唯一的错误信封工厂。
 *
 * <p>改造前这里有<b>三套</b>形状：业务错是 {@link ProblemDetail}（标题取 {@code getReasonPhrase()}，
 * 英文），过滤器里的未知租户是手拼的 Map（标题写死 {@code Tenant Not Found}），
 * 而框架自己抛的 404/405/415/406 走 Boot 默认错误页——{@code {timestamp,status,error,path}} 全英文，
 * 客户端要 {@code text/html} 时甚至回一页 Whitelabel。同一个接口，只看错误类型就能猜到是谁写的。
 *
 * <p>现在统一成：RFC 9457 problem+json、中文标题、{@code detail} 里说清"错在哪、应该是什么"、
 * 带 {@code instance} 指回请求路径；响应头显式写死 {@code application/problem+json}，
 * 这样错误体不再参与内容协商——{@code Accept: application/xml} 也拿得到完整的错误 JSON，
 * 而不是空 body，也不是 406 套 406 的死循环。
 */
public final class Problems {

    /** 错误响应固定用这个 Content-Type，不跟 Accept 走。 */
    public static final MediaType CONTENT_TYPE = MediaType.APPLICATION_PROBLEM_JSON;

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private Problems() {
    }

    /**
     * 造一个统一信封。
     *
     * @param status   真实 HTTP 状态，同时也是信封里的 {@code status}
     * @param detail   给人看的一句话，不能是英文异常原文
     * @param instance 请求路径，过滤器里没有 request 时可传 {@code null}
     */
    public static ProblemDetail of(HttpStatus status, String detail, String instance) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        // 显式写，别留给序列化层：forStatusAndDetail 造出来的 type 是 null，
        // 而 JSON 里出现 "type":null 的 RFC 9457 就不是 RFC 9457 了
        problem.setType(URI.create("about:blank"));
        problem.setTitle(titleOf(status));
        if (instance != null) {
            problem.setInstance(URI.create(instance));
        }
        return problem;
    }

    /**
     * 状态码 → 中文标题。只翻常见的那几个，其余退回标准的英文 reason phrase 而不是硬编码一个
     * "请求失败"，否则 418 之类会被抹成同一个标题、看日志时反而更难分辨。
     */
    public static String titleOf(HttpStatus status) {
        return switch (status.value()) {
            case 400 -> "请求有误";
            case 401 -> "未认证";
            case 403 -> "无权限";
            case 404 -> "资源不存在";
            case 405 -> "请求方法不支持";
            case 406 -> "无法产出客户端要求的格式";
            case 409 -> "资源已存在";
            case 413 -> "请求体过大";
            case 415 -> "请求体类型不支持";
            case 422 -> "请求语义有误";
            case 429 -> "请求过于频繁";
            case 500 -> "服务器内部错误";
            case 503 -> "服务不可用";
            default -> status.getReasonPhrase();
        };
    }

    /** {@code @ExceptionHandler} 一律返回它，避免 Body 自己再走一次内容协商。 */
    public static ResponseEntity<ProblemDetail> response(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).contentType(CONTENT_TYPE).body(problem);
    }

    /**
     * 过滤器在 MVC 之前，用不了 {@code ResponseEntity}，只能自己写流。
     * 这里逐字段抄 {@link ProblemDetail} 的序列化结果——字段集合必须一致，
     * 否则"过滤器写的 404"和"处理器写的 404"客户端要按两条路解析。
     * （键的顺序不同：Spring 那边是 Jackson 按字母序输出，JSON 对象本身无序，不影响解析。）
     */
    public static void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", problem.getType().toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        body.put("detail", problem.getDetail());
        if (problem.getInstance() != null) {
            body.put("instance", problem.getInstance().toString());
        }
        Map<String, Object> properties = problem.getProperties();
        if (properties != null) {
            properties.forEach(body::put);
        }

        response.setStatus(problem.getStatus());
        response.setContentType(CONTENT_TYPE + ";charset=UTF-8");
        MAPPER.writeValue(response.getOutputStream(), body);
    }
}