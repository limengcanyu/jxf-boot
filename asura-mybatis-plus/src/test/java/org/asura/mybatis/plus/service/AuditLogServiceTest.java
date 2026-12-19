package org.asura.mybatis.plus.service;

import org.asura.mybatis.plus.domain.repository.AuditLogRepository;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditLogServiceTest {

    private final AuditLogRepository repository = mock(AuditLogRepository.class);

    private final AuditLogService service = new AuditLogService(repository);

    @Test
    void searchPassesPagingThrough() {
        AuditLogRepository.Entry entry = new AuditLogRepository.Entry(1L, "ops-1", "小张", "t_user",
                "INSERT", "INSERT INTO t_user", LocalDateTime.of(2024, 5, 1, 10, 0));
        when(repository.search(2, 5)).thenReturn(new PageResult<>(List.of(entry), 2, 5, 6));

        PageResult<AuditLogRepository.Entry> result = service.search(2, 5);

        assertThat(result.items()).hasSize(1);
        assertThat(result.total()).isEqualTo(6);
        verify(repository).search(2, 5);
    }
}