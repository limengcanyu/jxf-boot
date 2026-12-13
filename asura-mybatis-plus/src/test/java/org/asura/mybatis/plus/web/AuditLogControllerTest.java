package org.asura.mybatis.plus.web;

import org.asura.mybatis.plus.domain.repository.AuditLogRepository;
import org.asura.mybatis.plus.service.AuditLogService;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuditLogController.class)
class AuditLogControllerTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    AuditLogService auditLogService;

    @Test
    void defaultsToFirstPageOfTwenty() throws Exception {
        AuditLogRepository.Entry entry = new AuditLogRepository.Entry(1L, "ops-1", "小张", "t_user",
                "INSERT", "INSERT INTO t_user", LocalDateTime.of(2024, 5, 1, 10, 0));
        when(auditLogService.search(eq(1), eq(20))).thenReturn(new PageResult<>(List.of(entry), 1, 20, 1));

        mvc.perform(get("/api/audit-logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].operatorId").value("ops-1"))
                .andExpect(jsonPath("$.items[0].commandType").value("INSERT"))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void explicitPagingIsForwarded() throws Exception {
        when(auditLogService.search(eq(3), eq(5))).thenReturn(new PageResult<>(List.of(), 3, 5, 0));

        mvc.perform(get("/api/audit-logs").param("page", "3").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(3))
                .andExpect(jsonPath("$.size").value(5));
    }
}