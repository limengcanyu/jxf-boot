package org.asura.flowable.web.dto;

import java.time.Instant;
import java.util.Map;

/**
 * 流程实例视图。
 *
 * <p>时间统一用 {@link Instant}（UTC）对外，避免 LocalDateTime 在不同时区的机器上
 * 序列化出不同的字符串——这点在 Elasticsearch 那轮已经踩过一次。
 *
 * @param status 见 {@code ProcessStatus}
 */
public record ProcessInstanceView(
        String processInstanceId,
        String processDefinitionId,
        String processDefinitionKey,
        String processDefinitionName,
        String businessKey,
        String status,
        String statusDescription,
        String initiator,
        Map<String, Object> variables,
        Instant startTime,
        Instant endTime,
        String deleteReason) {
}
