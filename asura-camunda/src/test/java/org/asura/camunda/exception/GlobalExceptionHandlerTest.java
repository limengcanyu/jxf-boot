package org.asura.camunda.exception;

import jakarta.validation.ConstraintViolationException;
import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.ApiResponse;
import org.camunda.bpm.engine.OptimisticLockingException;
import org.camunda.bpm.engine.ProcessEngineException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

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
    @DisplayName("引擎异常按 message 降级：流程定义/实例/任务不存在分别是 404")
    void engineErrorsAreMapped() {
        assertThat(handler.handleEngine(new ProcessEngineException("no processes deployed with key 'x'"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("execution with id 1 does not exist"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(handler.handleEngine(new ProcessEngineException("task 1 does not exist"))
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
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
}