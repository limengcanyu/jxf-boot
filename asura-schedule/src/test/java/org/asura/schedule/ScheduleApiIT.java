package org.asura.schedule;

import org.asura.schedule.domain.SettlementStatus;
import org.asura.schedule.persist.InMemorySettlementRepository;
import org.asura.schedule.service.JobExecutionRecorder;
import org.asura.test.Wait;
import org.junit.jupiter.api.BeforeEach;
import org.asura.schedule.testsupport.AbstractScheduleIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层契约：任务状态可查、手动触发返回 202、未知任务 404、暂停/恢复改的是真实触发器状态。
 */
@SpringBootTest(properties = {
        "schedule.settlement.auto-register=true",
        "schedule.settlement.cron=0 0 3 * * ?",
        "schedule.settlement.per-record-millis=20"
})
@AutoConfigureMockMvc
class ScheduleApiIT extends AbstractScheduleIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JobExecutionRecorder recorder;

    @Autowired
    private InMemorySettlementRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc.perform(post("/api/settlements/reset")).andExpect(status().isOk());
        // 同一 context 里上一个用例的执行记录会干扰"等 lastExecution"这类断言
        recorder.clear();
    }

    @Test
    @DisplayName("任务状态带 cron、触发器状态与下次触发时间")
    void jobStatusIsQueryable() throws Exception {
        mockMvc.perform(get("/api/jobs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobName").value("settlementJob"))
                .andExpect(jsonPath("$.cron").value("0 0 3 * * ?"))
                // 任务正在执行时触发器状态是 BLOCKED（@DisallowConcurrentExecution 的体现），空闲时才是 NORMAL
                .andExpect(jsonPath("$.triggerState").value(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is("NORMAL"), org.hamcrest.Matchers.is("BLOCKED"))))
                .andExpect(jsonPath("$.nextFireTime").isNotEmpty());
    }

    @Test
    @DisplayName("run-once 返回 202，任务在后台执行，随后状态里出现执行记录")
    void runOnceExecutesInBackground() throws Exception {
        mockMvc.perform(post("/api/jobs/{jobName}/run-once", "settlementJob"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobName").value("settlementJob"));

        // 等"执行记录"，不是等 DONE 计数：批里最后两条是坏数据，DONE 到 3 时 Job 还没走完
        Wait.until(() -> !recorder.recent("settlementJob").isEmpty(),
                Duration.ofSeconds(5), "等待这一轮执行完成");
        mockMvc.perform(get("/api/jobs"))
                .andExpect(jsonPath("$.lastExecution").isNotEmpty())
                .andExpect(jsonPath("$.recentExecutions").value(1));

        mockMvc.perform(get("/api/settlements/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.DONE").value(3));
    }

    @Test
    @DisplayName("未注册的任务返回 404，而不是 500 或空结果")
    void unknownJobReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/jobs/{jobName}", "noSuchJob"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("任务不存在"))
                .andExpect(jsonPath("$.detail").value("任务未注册：noSuchJob"));
    }

    @Test
    @DisplayName("路径不存在：404 + 中文标题，detail 不带 No static resource 这种内部说法")
    void unknownPathIsNotFoundWithChineseTitle() throws Exception {
        mockMvc.perform(get("/api/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("资源不存在"))
                .andExpect(jsonPath("$.detail").value("资源不存在：/api/nope"))
                // Boot 自带的处理给的是英文标题与 No static resource ...，出现即说明被它接走了
                .andExpect(jsonPath("$.title").value(org.hamcrest.Matchers.not("Not Found")));
    }

    @Test
    @DisplayName("动词不对：405 + 中文标题，detail 说明支持哪些方法")
    void wrongMethodIsMethodNotAllowedWithChineseTitle() throws Exception {
        mockMvc.perform(delete("/api/jobs"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("请求方法不支持"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("DELETE"),
                        org.hamcrest.Matchers.containsString("GET"))));
    }

    @Test
    @DisplayName("枚举参数取值不合法：400 且列出合法取值，不是 Failed to convert")
    void invalidEnumListsAllowedValues() throws Exception {
        mockMvc.perform(get("/api/settlements").param("status", "bogus"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("参数取值不合法"))
                .andExpect(jsonPath("$.detail").value(
                        "参数 status 的取值不合法：bogus，只接受：PENDING, DONE, FAILED, DEAD"))
                .andExpect(jsonPath("$.parameter").value("status"));
    }

    @Test
    @DisplayName("暂停后触发器状态变 PAUSED，恢复后不再是 PAUSED")
    void pauseAndResumeChangeTriggerState() throws Exception {
        mockMvc.perform(post("/api/jobs/{jobName}/pause", "settlementJob"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.triggerState").value("PAUSED"));

        mockMvc.perform(post("/api/jobs/{jobName}/resume", "settlementJob"))
                .andExpect(status().isOk())
                // 任务正在执行时触发器状态是 BLOCKED（@DisallowConcurrentExecution 的体现），空闲时才是 NORMAL
                .andExpect(jsonPath("$.triggerState").value(org.hamcrest.Matchers.anyOf(
                        org.hamcrest.Matchers.is("NORMAL"), org.hamcrest.Matchers.is("BLOCKED"))));
    }

    @Test
    @DisplayName("结算单可按状态过滤，DEAD 能被单独捞出来处理")
    void settlementsCanBeFilteredByStatus() throws Exception {
        mockMvc.perform(get("/api/settlements").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6));

        // 跑两轮：坏数据第 1 轮 FAILED、第 2 轮仍 FAILED（上限 3），好数据全 DONE
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/jobs/{jobName}/run-once", "settlementJob"))
                    .andExpect(status().isAccepted());
            waitForExecutions(i + 1);
        }

        mockMvc.perform(get("/api/settlements").param("status", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].attempts").value(2))
                .andExpect(jsonPath("$[0].lastError").isNotEmpty());
    }

    private void waitForExecutions(int expected) {
        Wait.until(() -> {
            try {
                String body = mockMvc.perform(get("/api/jobs"))
                        .andReturn().getResponse().getContentAsString();
                return body.contains("\"recentExecutions\":" + expected);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }, Duration.ofSeconds(5), "等待第 " + expected + " 次执行完成");
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry, "it_schedule_api");
    }
}
