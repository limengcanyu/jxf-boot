package org.asura.statemachine.exception;

import org.springframework.http.HttpStatus;

/**
 * 业务异常基类：携带 HTTP 状态，由 web 层统一翻译成 ProblemDetail。
 * 内置的 IllegalArgumentException/IllegalStateException 不要直接往上抛——它们既说不清语义，
 * 又会被通用的异常映射误判成 400/409。
 */
public abstract class OrderException extends RuntimeException {

    private final HttpStatus status;

    protected OrderException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /**
     * 问题标题，由每个子类给一句具体的。
     * <p>
     * 声明成抽象而不是"按状态码推导 + 子类覆写"：一个状态码背后往往是几件不同的事
     * （409 既可能是订单号重复，也可能是状态已被并发推进），按状态码推导只能给出
     * 「状态冲突」这种没有信息量的词，前端还是要解析 detail 的中文才能区分。
     * <p>
     * 原来所有业务异常共用「业务处理失败」一个标题——404 说"处理失败"本身就自相矛盾。
     */
    public abstract String getTitle();
}