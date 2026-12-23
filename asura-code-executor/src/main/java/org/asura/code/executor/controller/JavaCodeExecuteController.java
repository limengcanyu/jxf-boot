package org.asura.code.executor.controller;

import lombok.extern.slf4j.Slf4j;
import org.asura.code.executor.config.CodeExecutorProperties;
import org.asura.code.executor.core.JavaCodeValidator;
import org.asura.code.executor.core.JavaSourceRunner;
import org.asura.code.executor.dto.ExecuteResult;
import org.asura.code.executor.dto.ResultDTO;
import org.asura.code.executor.util.ClassNameResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 提交一段 Java 源码，编译并运行，把输出返回。
 *
 * <p>整改前这里的两个接口都是空壳：读完文件、解析完类名，直接
 * {@code return ResultDTO.success("")}——代码从来没有被执行过，接口永远返回
 * {@code {"code":200,"data":""}}。而真正干活的 {@code JavaCodeExecutor}（1103 行）
 * 在整个 main 代码里零引用。
 *
 * <p>接口默认不注册：{@code asura.code-executor.enabled} 为 {@code true} 时才生效。
 * 它们能把任意 Java 代码跑起来，默认暴露在公网上等于开放远程代码执行。
 */
@Slf4j
@RestController
@RequestMapping("/api/java/execute")
@ConditionalOnProperty(prefix = "asura.code-executor", name = "enabled", havingValue = "true")
public class JavaCodeExecuteController {

    private final JavaSourceRunner runner;
    private final JavaCodeValidator validator;
    private final ClassNameResolver classNameResolver;
    private final CodeExecutorProperties properties;

    public JavaCodeExecuteController(JavaSourceRunner runner,
                                     JavaCodeValidator validator,
                                     ClassNameResolver classNameResolver,
                                     CodeExecutorProperties properties) {
        this.runner = runner;
        this.validator = validator;
        this.classNameResolver = classNameResolver;
        this.properties = properties;
    }

    /** 文本提交。 */
    @PostMapping("/code")
    public ResponseEntity<ResultDTO<ExecuteResult>> runByCode(
            @RequestParam("javaCode") String javaCode,
            @RequestParam(value = "className", required = false) String className) {
        return respond(execute(javaCode, className, "文本提交"));
    }

    /** 文件上传，只接受 .java。 */
    @PostMapping("/upload")
    public ResponseEntity<ResultDTO<ExecuteResult>> runByFile(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return respond(ResultDTO.of(400, "上传文件不能为空", null));
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !originalFilename.endsWith(".java")) {
            return respond(ResultDTO.of(400, "仅支持 .java 文件", null));
        }
        if (file.getSize() > properties.maxSourceBytes()) {
            return respond(ResultDTO.of(400, "源码超过 " + properties.maxSourceBytes() + " 字节", null));
        }
        String source;
        try (InputStream in = file.getInputStream()) {
            source = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("读取上传文件失败：{}", e.getMessage());
            return respond(ResultDTO.of(400, "读取上传文件失败，请重新上传", null));
        }
        return respond(execute(source, classNameResolver.resolveFromFileName(originalFilename), "文件上传"));
    }

    /**
     * 业务码 → HTTP 状态码，两者必须一致。
     *
     * <p>整改前早退分支一律 HTTP 200 + body {@code code:400}：同一个接口，没传 {@code javaCode}
     * 是 400、源码为空是 200——前端按 HTTP 分支会把失败当成功，按 body 分支又得给每个接口写两套。
     *
     * <p>错误响应额外写死 {@code application/json}：不写的话，{@code Accept: application/xml}
     * 时错误体自己就发不出去（空 body）。成功响应**不写**——写了就等于无视 {@code Accept}，
     * 客户端要 XML 也只能拿到 JSON，连 406 都不会有。
     */
    static <T> ResponseEntity<ResultDTO<T>> respond(ResultDTO<T> body) {
        HttpStatus status = HttpStatus.resolve(body.code());
        HttpStatus resolved = status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(resolved);
        if (resolved.isError()) {
            builder.contentType(MediaType.APPLICATION_JSON);
        }
        return builder.body(body);
    }

    private ResultDTO<ExecuteResult> execute(String source, String className, String channel) {
        if (source == null || source.isBlank()) {
            return ResultDTO.of(400, "Java 源码不能为空", null);
        }
        // 按 UTF-8 字节数比，和配置名 max-source-bytes 以及 /upload 那条分支保持一致
        if (source.getBytes(StandardCharsets.UTF_8).length > properties.maxSourceBytes()) {
            return ResultDTO.of(400, "源码超过 " + properties.maxSourceBytes() + " 字节", null);
        }

        // 顺序：先跑解析/黑名单，再取类名。反过来的话，语法错误的源码会先在取类名那一步
        // 被拦成"源码有语法错误，无法确定类名"，把"第几行第几列期望什么"的具体提示挤掉。
        List<String> problems = validator.validate(source);
        if (!problems.isEmpty()) {
            // 这是黑名单，能挡掉常见的误用和明显的恶意写法，但不是安全边界。
            // 真正的隔离在 JavaSourceRunner 的子进程里。
            return ResultDTO.of(400, "源码未通过校验：" + String.join("；", problems), null);
        }

        String resolvedName = (className == null || className.isBlank())
                ? classNameResolver.resolveClassName(source)
                : className;

        log.info("[{}] 执行 {}，{} 字符", channel, resolvedName, source.length());
        ExecuteResult result = runner.run(resolvedName, source);
        log.info("[{}] {} 执行完成，success={}，耗时 {}ms",
                channel, resolvedName, result.success(), result.elapsedMs());

        return result.success()
                ? ResultDTO.success(result)
                : ResultDTO.of(400, result.compileError() != null ? "编译失败" : "执行失败", result);
    }
}