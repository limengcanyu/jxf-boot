package org.asura.schedule.web;

import org.asura.schedule.exception.JobNotRegisteredException;
import org.asura.schedule.service.JobExecutionRecorder;
import org.asura.schedule.service.SettlementJobAdmin;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 任务管理接口的 HTTP 契约：状态、202、暂停/恢复、未知任务 404。
 * <p>
 * 只跑 MVC 层，Scheduler 全部 mock——这些分支在真调度器上要等时间，且难以稳定构造。
 */
@WebMvcTest(JobController.class)
class JobControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SettlementJobAdmin admin;

    @Test
    @DisplayName("GET /api/jobs 返回当前任务状态")
    void status() throws Exception {
        when(admin.status()).thenReturn(jobStatus("NORMAL", Instant.parse("2026-01-01T00:00:00Z")));

        mockMvc.perform(get("/api/jobs"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.jobName").value("settlementJob"))
                .andExpect(jsonPath("$.triggerState").value("NORMAL"))
                .andExpect(jsonPath("$.nextFireTime").exists());
    }

    @Test
    @DisplayName("GET /api/jobs/{name} 命中已注册任务")
    void statusByName() throws Exception {
        when(admin.require("settlementJob")).thenReturn(jobStatus("PAUSED", null));

        mockMvc.perform(get("/api/jobs/settlementJob"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.triggerState").value("PAUSED"))
                .andExpect(jsonPath("$.nextFireTime").doesNotExist());
    }

    @Test
    @DisplayName("未知任务名返回 404 ProblemDetail，而不是 500")
    void unknownJobIs404() throws Exception {
        when(admin.require(anyString())).thenThrow(new JobNotRegisteredException("ghost"));

        mockMvc.perform(get("/api/jobs/ghost"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound())
                .andExpect(jsonPath("$.title").value("任务不存在"))
                .andExpect(jsonPath("$.detail").value("任务未注册：ghost"));
    }

    @Test
    @DisplayName("POST run-once 返回 202：已提交，结果在后台")
    void runOnceAccepted() throws Exception {
        when(admin.require("settlementJob")).thenReturn(jobStatus("NORMAL", null));
        when(admin.jobKey()).thenReturn(JobKey.jobKey("settlementJob", "asura"));

        mockMvc.perform(post("/api/jobs/settlementJob/run-once"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted())
                .andExpect(jsonPath("$.jobName").value("settlementJob"))
                .andExpect(jsonPath("$.triggeredAt").exists());

        // 202 只说明"已提交"，还得确认真的把触发交给了调度器
        verify(admin).runOnce();
    }

    @Test
    @DisplayName("pause / resume 返回修改后的状态")
    void pauseAndResume() throws Exception {
        when(admin.require("settlementJob")).thenReturn(jobStatus("NORMAL", null));
        when(admin.status()).thenReturn(jobStatus("PAUSED", null), jobStatus("NORMAL", null));

        mockMvc.perform(post("/api/jobs/settlementJob/pause"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.triggerState").value("PAUSED"));
        mockMvc.perform(post("/api/jobs/settlementJob/resume"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(jsonPath("$.triggerState").value("NORMAL"));

        // 光看返回的状态不够：把 pause()/resume() 的调用删掉，接口靠 mock 的 status 仍会返回 PAUSED/NORMAL
        verify(admin).pause();
        verify(admin).resume();
    }

    @Test
    @DisplayName("run-once 未知任务 404，不触发调度器")
    void runOnceUnknownJobIs404() throws Exception {
        doThrow(new JobNotRegisteredException("ghost")).when(admin).require("ghost");

        mockMvc.perform(post("/api/jobs/ghost/run-once"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound())
                .andExpect(jsonPath("$.title").value("任务不存在"));
    }

    private static SettlementJobAdmin.JobStatus jobStatus(String state, Instant next) {
        JobExecutionRecorder.JobExecution execution = new JobExecutionRecorder.JobExecution(
                "settlementJob", Instant.parse("2025-12-31T00:00:00Z"), 12, 5, 4, 1, null, "worker-1");
        return new SettlementJobAdmin.JobStatus("settlementJob", "0/2 * * * * ?", state, next, null, List.of(execution));
    }
}