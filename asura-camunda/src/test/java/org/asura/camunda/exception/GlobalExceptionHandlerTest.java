package org.asura.camunda.exception;

import jakarta.validation.ConstraintViolationException;
import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.ApiResponse;
import org.camunda.bpm.engine.OptimisticLockingException;
import org.camunda.bpm.engine.ProcessEngineException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 异常到 HTTP 状态的映射。每一条都要证明"调用方的错返回 4xx"，而不是一律 500。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("业务异常：按错误码给状态与 code")
    void bizException() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleBiz(new BizException(ErrorCode.TASK_STATE_CONFLICT, "已被 alice 签收"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo("WF-409-001");
        assertThat(response.getBody().message()).contains("已被 alice 签收");
    }

    @Test
    @DisplayName("字段校验失败：400，错误按 field message 拼接")
    void validationErrors() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "businessKey", "不能为空"));
        binding.addError(new FieldError("request", "leaveDays", "至少1天"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                mock(MethodParameter.class), binding);

        ResponseEntity<ApiResponse<Void>> response = handler.handleInvalid(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).contains("businessKey 不能为空").contains("leaveDays 至少1天");
    }

    @Test
    @DisplayName("约束校验失败：400，原样带出 message")
    void constraintViolation() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleConstraint(new ConstraintViolationException("page 必须大于 0", null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).contains("page 必须大于 0");
    }

    @Test
    @DisplayName("缺少必填参数：400，指出参数名")
    void missingParameter() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleMissingParam(
                new MissingServletRequestParameterException("definitionKey", "String"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("缺少必填参数：definitionKey");
    }

    @Test
    @DisplayName("请求体不可读：400，且不回内部字段路径")
    void bodyNotReadable() {
        HttpMessageNotReadableException ex = mock(HttpMessageNotReadableException.class);
        when(ex.getMostSpecificCause()).thenReturn(new RuntimeException("Unexpected character at offset 12"));

        ResponseEntity<ApiResponse<Void>> response = handler.handleNotReadable(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("请求体格式不正确");
    }

    @Test
    @DisplayName("参数类型不匹配：400，指出参数名")
    void typeMismatch() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleTypeMismatch(
                new MethodArgumentTypeMismatchException("abc", Integer.class, "page", null, null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("参数格式不正确：page");
    }

    @Test
    @DisplayName("引擎乐观锁冲突：409，提示重试")
    void optimisticLock() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleOptimisticLock(
                new OptimisticLockingException("version mismatch"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo("WF-409-002");
    }

    @Test
    @DisplayName("引擎异常按真实文案降级：Cannot find task/execution/process definition 都是 404，不是 500")
    void engineErrorsAreMapped() {
        // 这三条是 Camunda 7.21 实际抛出的原文（从 camunda-engine jar 的常量池里核对过），
        // 早先按 "task" + "does not exist" 两个片段匹配，三条全落空，一律 500。
        assertThat(handler.handleEngine(new ProcessEngineException("no processes deployed with key 'x'"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("Cannot find task with id 'bogus'"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("Cannot find execution with id 'bogus'"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("Cannot find process definition with id 'bogus'"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("Cannot find process instance with id 'bogus'"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("引擎异常：旧版 does not exist 文案也认，大小写不敏感")
    void engineErrorsMatchLegacyAndCaseInsensitive() {
        assertThat(handler.handleEngine(new ProcessEngineException("TASK 1 does not exist"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("The execution with id 1 does not exist"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("Process definition with key 'x' not found"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("引擎异常：execution 与 process instance 两种说法都不沾、也不是 with id 语法时仍是 500")
    void engineErrorWithoutInstanceWordingIsServerError() {
        assertThat(handler.handleEngine(new ProcessEngineException("optimistic locking failed on entity"))
                .getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(handler.handleEngine(new ProcessEngineException("execution 1 has no matching process instance"))
                .getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(handler.handleEngine(new ProcessEngineException("execution with id 1 is suspended"))
                .getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("引擎异常：提到 task 但语义不是找不到（如已签收）时仍是 500，不误报 404")
    void engineErrorMentionsTaskButIsNotMissing() {
        assertThat(handler.handleEngine(new ProcessEngineException("Task 1 is already claimed by alice"))
                .getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("引擎异常认不出时 500，且只回通用文案")
    void unknownEngineErrorHidesDetails() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleEngine(new ProcessEngineException("deadlock found when trying to get lock"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().message()).isEqualTo(ErrorCode.ENGINE_ERROR.message());
    }

    @Test
    @DisplayName("未预期异常：500 + 系统繁忙，不暴露异常 message")
    void unexpectedHidesDetails() {
        ResponseEntity<ApiResponse<Void>> response =
                handler.handleUnexpected(new IllegalStateException("jdbc url user=root password=..."));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().message()).isEqualTo("系统繁忙，请稍后重试");
    }

    @Test
    @DisplayName("异常 message 为 null 时不 NPE")
    void engineErrorWithNullMessage() {
        ProcessEngineException ex = mock(ProcessEngineException.class);
        when(ex.getMessage()).thenReturn(null);

        assertThat(handler.handleEngine(ex).getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @DisplayName("BizException 只带错误码时 message 就是错误码文案")
    void bizExceptionWithoutDetail() {
        BizException ex = new BizException(ErrorCode.INSTANCE_NOT_FOUND);

        assertThat(ex.getMessage()).isEqualTo("流程实例不存在或已结束");
        assertThat(handler.handleBiz(ex).getBody().message()).isEqualTo("流程实例不存在或已结束");
        assertThat(List.of(ErrorCode.values()).stream().map(ErrorCode::code).distinct().count())
                .isEqualTo(ErrorCode.values().length);
    }

    @Test
    @DisplayName("路径不存在：404 且带 WF-404-000，不被兜底抬成 500")
    void noResourceIs404() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "No static resource api/nope", "api/nope"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().code()).isEqualTo("WF-404-000");
        assertThat(response.getBody().message()).isEqualTo("路径不存在：/api/nope");
    }

    @Test
    @DisplayName("方法不支持：405 且列出该路径支持哪些方法，不被抬成 500")
    void methodNotSupportedIs405() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("GET", List.of("POST", "DELETE")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody().code()).isEqualTo("WF-405-001");
        assertThat(response.getBody().message()).contains("GET").contains("POST");
    }

    @Test
    @DisplayName("Content-Type 不支持：415 且点名收到的类型，不被抬成 500")
    void mediaTypeNotSupportedIs415() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleMediaTypeNotSupported(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody().code()).isEqualTo("WF-415-001");
        assertThat(response.getBody().message()).contains("text/plain");
    }


    @Test
    @DisplayName("流程变量缺失导致表达式求值失败：400 并说明原因，不是 500「系统繁忙」")
    void unknownVariableIsBadRequest() {
        ResponseEntity<ApiResponse<Void>> response = handler.handleEngine(new ProcessEngineException(
                "Unknown property used in expression: ${applicant}. Cause: Cannot resolve identifier 'applicant'"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().code()).isEqualTo("WF-400-001");
        assertThat(response.getBody().message()).contains("流程变量缺失").contains("applicant");
    }
}
