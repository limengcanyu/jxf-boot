package org.asura.mybatis.plus.service;

import org.asura.mybatis.plus.domain.repository.AuditLogRepository;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.springframework.stereotype.Service;

@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    public PageResult<AuditLogRepository.Entry> search(int page, int size) {
        return auditLogRepository.search(page, size);
    }
}
