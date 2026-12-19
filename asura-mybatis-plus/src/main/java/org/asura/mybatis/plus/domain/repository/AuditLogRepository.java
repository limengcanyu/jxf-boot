package org.asura.mybatis.plus.domain.repository;

import org.asura.mybatis.plus.service.dto.PageResult;

import java.time.LocalDateTime;

public interface AuditLogRepository {

    PageResult<Entry> search(int page, int size);

    record Entry(Long id, String operatorId, String operatorName, String tableName,
                 String commandType, String sqlText, LocalDateTime occurredAt) {
    }
}
