package org.asura.flowable.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * 流程实例状态。
 *
 * <p>Flowable 自身用的是字符串常量（{@code HistoricProcessInstance#getState()}），
 * 对外暴露时收敛成枚举，避免调用方拿到魔法字符串自己判断。
 */
public enum ProcessStatus {

    RUNNING("running", "运行中"),
    SUSPENDED("suspended", "已挂起"),
    COMPLETED("completed", "已完成"),
    TERMINATED("terminated", "已终止");

    private final String code;
    private final String description;

    ProcessStatus(String code, String description) {
        this.code = code;
        this.description = description;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public static Optional<ProcessStatus> fromCode(String code) {
        return Arrays.stream(values())
                .filter(status -> status.code.equals(code))
                .findFirst();
    }
}