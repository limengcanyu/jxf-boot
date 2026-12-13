package org.asura.mybatis.plus.infrastructure.persistence;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.mybatis.plus.domain.repository.AuditLogRepository;
import org.asura.mybatis.plus.infrastructure.persistence.entity.AuditLogEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.AuditLogMapper;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditLogRepositoryImplTest {

    private final AuditLogMapper auditLogMapper = mock(AuditLogMapper.class);

    private final AuditLogRepositoryImpl repository = new AuditLogRepositoryImpl(auditLogMapper);

    @Test
    void searchMapsEntitiesToEntries() {
        when(auditLogMapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<AuditLogEntity> request = invocation.getArgument(0);
            request.setRecords(List.of(auditLog()));
            request.setTotal(1);
            return request;
        });

        PageResult<AuditLogRepository.Entry> result = repository.search(1, 20);

        assertThat(result.items()).singleElement().satisfies(entry -> {
            assertThat(entry.id()).isEqualTo(1L);
            assertThat(entry.operatorId()).isEqualTo("ops-1");
            assertThat(entry.operatorName()).isEqualTo("小张");
            assertThat(entry.tableName()).isEqualTo("t_user");
            assertThat(entry.commandType()).isEqualTo("INSERT");
            assertThat(entry.sqlText()).contains("INSERT INTO t_user");
        });
        assertThat(result.total()).isEqualTo(1);
    }

    @Test
    void searchClampsPageAndSizeToSafeRange() {
        when(auditLogMapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<AuditLogEntity> request = invocation.getArgument(0);
            request.setRecords(List.of());
            return request;
        });

        repository.search(0, 0);

        @SuppressWarnings({"unchecked", "rawtypes"})
        ArgumentCaptor<Page<AuditLogEntity>> captor = (ArgumentCaptor) ArgumentCaptor.forClass(Page.class);
        verify(auditLogMapper).selectPage(captor.capture(), any());
        assertThat(captor.getValue().getCurrent()).isEqualTo(1);
        assertThat(captor.getValue().getSize()).isEqualTo(1);
    }

    private static AuditLogEntity auditLog() {
        AuditLogEntity entity = new AuditLogEntity();
        entity.setId(1L);
        entity.setOperatorId("ops-1");
        entity.setOperatorName("小张");
        entity.setTableName("t_user");
        entity.setCommandType("INSERT");
        entity.setSqlText("INSERT INTO t_user (username) VALUES (?)");
        entity.setOccurredAt(LocalDateTime.of(2024, 5, 1, 10, 0));
        return entity;
    }
}