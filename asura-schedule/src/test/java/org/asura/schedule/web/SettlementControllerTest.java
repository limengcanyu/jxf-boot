package org.asura.schedule.web;

import org.asura.schedule.domain.SettlementRecord;
import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.asura.schedule.service.SettlementService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 结算单查询接口：状态过滤、汇总、重置。
 */
@WebMvcTest(SettlementController.class)
class SettlementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private InMemorySettlementRepository repository;

    @MockitoBean
    private SettlementService settlementService;

    @Test
    @DisplayName("不传 status 返回全部，按 id 升序")
    void listAllSortedById() throws Exception {
        when(repository.findAll()).thenReturn(List.of(
                record("S-2", SettlementStatus.DONE), record("S-1", SettlementStatus.PENDING)));

        mockMvc.perform(get("/api/settlements"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value("S-1"))
                .andExpect(jsonPath("$[1].status").value("DONE"));
    }

    @Test
    @DisplayName("传 status 只返回该状态")
    void listFilteredByStatus() throws Exception {
        when(repository.findAll()).thenReturn(List.of(
                record("S-2", SettlementStatus.DONE), record("S-3", SettlementStatus.DEAD)));

        mockMvc.perform(get("/api/settlements").param("status", "DEAD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value("S-3"));
    }

    @Test
    @DisplayName("summary 汇总四种状态并给总数")
    void summary() throws Exception {
        Map<SettlementStatus, Long> counts = new EnumMap<>(SettlementStatus.class);
        counts.put(SettlementStatus.PENDING, 4L);
        counts.put(SettlementStatus.DONE, 2L);
        when(repository.countByStatus()).thenReturn(counts);

        mockMvc.perform(get("/api/settlements/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.counts.PENDING").value(4));
    }

    @Test
    @DisplayName("reset 调 service 重置后返回最新汇总")
    void reset() throws Exception {
        Map<SettlementStatus, Long> counts = new EnumMap<>(SettlementStatus.class);
        counts.put(SettlementStatus.PENDING, 6L);
        when(repository.countByStatus()).thenReturn(counts);

        mockMvc.perform(post("/api/settlements/reset"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6))
                .andExpect(jsonPath("$.counts.PENDING").value(6));

        // 汇总来自 mock，不看这一眼的话"reset 只返回汇总而不重置"也能过
        verify(settlementService).reset();
    }

    private static SettlementRecord record(String id, SettlementStatus status) {
        return new SettlementRecord(id, "ORD-" + id, new BigDecimal("10.00"), status, 0, null, Instant.now());
    }
}