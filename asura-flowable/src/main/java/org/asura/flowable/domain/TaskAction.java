package org.asura.flowable.domain;

import java.util.Arrays;
import java.util.Optional;

/**
 * 审批动作。
 *
 * <p>只保留任务完成时的两种结果，签收/委派/转办是独立接口，不混进这个枚举——
 * 之前把它们放进来，结果 switch 里写了五个没人走的分支。
 */
public enum TaskAction {

    APPROVE("approve", true),
    REJECT("reject", false);

    /** 对外接口使用的动作码。 */
    private final String code;

    /** 写入流程变量 approved 的取值，BPMN 网关条件依赖它。 */
    private final boolean approved;

    TaskAction(String code, boolean approved) {
        this.code = code;
        this.approved = approved;
    }

    public String getCode() {
        return code;
    }

    public boolean isApproved() {
        return approved;
    }

    public static Optional<TaskAction> fromCode(String code) {
        return Arrays.stream(values())
                .filter(action -> action.code.equalsIgnoreCase(code))
                .findFirst();
    }
}