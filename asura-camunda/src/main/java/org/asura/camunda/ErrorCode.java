package org.asura.camunda;

import org.springframework.http.HttpStatus;

/**
 * 业务错误码。HTTP 状态与错误码分离，便于前端按 code 分支、监控按状态码聚合。
 */
public enum ErrorCode {

    /** 请求参数不合法 */
    INVALID_ARGUMENT("WF-400-001", "请求参数不合法", HttpStatus.BAD_REQUEST),
    /** 流程定义不存在（key 写错、未部署、或版本已被删除） */
    DEFINITION_NOT_FOUND("WF-404-001", "流程定义不存在", HttpStatus.NOT_FOUND),
    /** 流程实例不存在或已结束 */
    INSTANCE_NOT_FOUND("WF-404-002", "流程实例不存在或已结束", HttpStatus.NOT_FOUND),
    /** 任务不存在或已被处理 */
    TASK_NOT_FOUND("WF-404-003", "任务不存在或已被他人处理", HttpStatus.NOT_FOUND),
    /** 任务已被签收/完成，状态不再允许该操作 */
    TASK_STATE_CONFLICT("WF-409-001", "任务状态已变更，请刷新后重试", HttpStatus.CONFLICT),
    /** 引擎乐观锁冲突：并发处理同一任务时的典型表现 */
    CONCURRENT_MODIFICATION("WF-409-002", "数据已被并发修改，请重试", HttpStatus.CONFLICT),
    /** 流程实例已存在（businessKey 幂等冲突） */
    DUPLICATE_BUSINESS_KEY("WF-409-003", "业务单据已提交过流程", HttpStatus.CONFLICT),
    /** 消息匹配到多个流程实例，无法确定投递给谁（多半是缺 businessKey） */
    MESSAGE_CORRELATION_AMBIGUOUS("WF-409-004", "消息匹配到多个流程实例，请带上更精确的关联键", HttpStatus.CONFLICT),
    /** 引擎内部错误 */
    ENGINE_ERROR("WF-500-001", "流程引擎处理失败", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus status;

    ErrorCode(String code, String message, HttpStatus status) {
        this.code = code;
        this.message = message;
        this.status = status;
    }

    public String code() {
        return code;
    }

    public String message() {
        return message;
    }

    public HttpStatus status() {
        return status;
    }
}
