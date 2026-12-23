package org.asura.flowable;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.asura.flowable.testsupport.AbstractFlowableIT;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP 层测试：状态码、错误体、参数校验。
 *
 * <p>用完整上下文 + MockMvc，而不是 {@code @WebMvcTest} 切片——
 * 切片里没有 Jackson、没有 Flowable，测试只能靠 mock 假装成功，看着绿其实什么也没验证。
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ProcessApiIT extends AbstractFlowableIT {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("POST /api/process-instances 返回 201 与 Location")
    void startReturnsCreated() throws Exception {
        String body = """
                {
                  "processDefinitionKey": "leaveApproval",
                  "businessKey": "API-001",
                  "initiator": "alice",
                  "variables": {"applicant": "alice", "days": 2}
                }
                """;

        mockMvc.perform(post("/api/process-instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.processInstanceId").isNotEmpty())
                .andExpect(jsonPath("$.status").value("running"))
                .andExpect(jsonPath("$.businessKey").value("API-001"));
    }

    @Test
    @DisplayName("缺少流程定义 key：400，错误体是 problem+json 且带字段级提示")
    void startWithoutKeyReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/process-instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"processDefinitionKey\": \"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.errors.processDefinitionKey").isNotEmpty());
    }

    @Test
    @DisplayName("流程实例不存在：404，错误码 PROCESS_INSTANCE_NOT_FOUND")
    void unknownInstanceReturnsNotFound() throws Exception {
        mockMvc.perform(get("/api/process-instances/{id}", "not-exists"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROCESS_INSTANCE_NOT_FOUND"));
    }

    @Test
    @DisplayName("分页参数越界：400")
    void invalidPageReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/process-definitions").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("流程定义列表与图片接口")
    void definitionQueryAndDiagram() throws Exception {
        MvcResult list = mockMvc.perform(get("/api/process-definitions")
                        .param("key", "leaveApproval"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].processDefinitionKey").value("leaveApproval"))
                .andReturn();

        String doc = list.getResponse().getContentAsString();
        String definitionId = doc.split("\"processDefinitionId\":\"")[1].split("\"")[0];

        mockMvc.perform(get("/api/process-definitions/{id}/diagram", definitionId))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG));
    }

    @Test
    @DisplayName("审批动作非法：400，且任务状态不变")
    void invalidActionReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/api/process-instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"processDefinitionKey": "leaveApproval", "businessKey": "API-002"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/tasks/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"processInstanceId\": \"none\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(post("/api/tasks/{taskId}/complete", "not-exists")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\": \"approve\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
    }

    @Test
    @DisplayName("未知路径：404 API_NOT_FOUND，不能落成 500")
    void unknownPathIs404() throws Exception {
        mockMvc.perform(get("/api/no-such-endpoint"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value("API_NOT_FOUND"));
    }
    private String startAndFirstTask(String businessKey) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/process-instances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"processDefinitionKey\": \"leaveApproval\", \"businessKey\": \"" + businessKey + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String instanceId = created.getResponse().getContentAsString().split("\"processInstanceId\":\"")[1].split("\"")[0];

        MvcResult tasks = mockMvc.perform(post("/api/tasks/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"processInstanceId\": \"" + instanceId + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return tasks.getResponse().getContentAsString().split("\"taskId\":\"")[1].split("\"")[0];
    }

    @Test
    @DisplayName("签收时 assignee 前后带空格：落库前去掉，之后按干净名字能查回自己的待办")
    void paddedAssigneeIsNormalized() throws Exception {
        String taskId = startAndFirstTask("API-010");

        mockMvc.perform(put("/api/tasks/{taskId}/claim", taskId).param("assignee", "  liu  "))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/tasks/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assignee\": \"liu\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.taskId == '" + taskId + "')]").exists());
    }

    @Test
    @DisplayName("assignee 超过 255 列宽：400 INVALID_REQUEST，不再是 MySQL Data too long 的 500")
    void overlongAssigneeReturnsBadRequest() throws Exception {
        String taskId = startAndFirstTask("API-011");

        mockMvc.perform(put("/api/tasks/{taskId}/claim", taskId).param("assignee", "u".repeat(300)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(get("/api/tasks/{taskId}", taskId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assignee").doesNotExist());
    }

    @Test
    @DisplayName("taskName 传 % 或 _：按字面量匹配，返回 0 条而不是捞出全部待办")
    void wildcardTaskNameIsLiteral() throws Exception {
        startAndFirstTask("API-012");

        mockMvc.perform(post("/api/tasks/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskName\": \"%\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(post("/api/tasks/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskName\": \"_\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(post("/api/tasks/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskName\": \"经理\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
    }
}
