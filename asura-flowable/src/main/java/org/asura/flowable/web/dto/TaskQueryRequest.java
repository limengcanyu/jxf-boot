package org.asura.flowable.web.dto;

/**
 * 待办任务查询条件，字段为空即不参与过滤。
 *
 * @param claimed true 只查已签收，false 只查未签收，null 不限
 */
public record TaskQueryRequest(
        String taskName,
        String taskKey,
        String processInstanceId,
        String processDefinitionKey,
        String businessKey,
        String assignee,
        String candidateUser,
        String candidateGroup,
        Boolean claimed) {
}
