package org.asura.mybatis.plus.web.dto;

import org.asura.mybatis.plus.domain.repository.AuditLogRepository;

import java.time.LocalDateTime;

public record AuditLogResponse(Long id, String operatorId, String operatorName, String tableName,
                               String commandType, String sqlText, LocalDateTime occurredAt) {

    public static AuditLogResponse from(AuditLogRepository.Entry entry) {
        return new AuditLogResponse(entry.id(), entry.operatorId(), entry.operatorName(), entry.tableName(),
                entry.commandType(), entry.sqlText(), entry.occurredAt());
    }
}
