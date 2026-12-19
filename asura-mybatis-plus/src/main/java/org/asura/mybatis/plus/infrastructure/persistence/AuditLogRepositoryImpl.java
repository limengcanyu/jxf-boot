package org.asura.mybatis.plus.infrastructure.persistence;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.mybatis.plus.domain.repository.AuditLogRepository;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AuditLogMapper;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class AuditLogRepositoryImpl implements AuditLogRepository {

    private final AuditLogMapper auditLogMapper;

    public AuditLogRepositoryImpl(AuditLogMapper auditLogMapper) {
        this.auditLogMapper = auditLogMapper;
    }

    @Override
    public PageResult<Entry> search(int page, int size) {
        Page<AuditLogEntity> request = new Page<>(Math.max(page, 1), Math.min(Math.max(size, 1), 200));
        Page<AuditLogEntity> result = auditLogMapper.selectPage(request,
                Wrappers.<AuditLogEntity>lambdaQuery().orderByDesc(AuditLogEntity::getId));
        List<Entry> entries = result.getRecords().stream()
                .map(entity -> new Entry(entity.getId(), entity.getOperatorId(), entity.getOperatorName(),
                        entity.getTableName(), entity.getCommandType(), entity.getSqlText(), entity.getOccurredAt()))
                .toList();
        return new PageResult<>(entries, result.getCurrent(), result.getSize(), result.getTotal());
    }
}
