package org.asura.camunda;

import org.asura.camunda.dto.CompleteTaskRequest;
import org.asura.camunda.dto.ProcessInstanceView;
import org.asura.camunda.process.ProcessInstanceService;
import org.asura.camunda.process.WorkflowTaskService;
import org.camunda.bpm.engine.RuntimeService;
import org.camunda.bpm.engine.TaskService;
import org.camunda.bpm.engine.task.Task;
import org.asura.camunda.testsupport.AbstractCamundaIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 订单履约流程测试：验证消息启动和并行网关。
 */
@SpringBootTest(properties = "camunda.bpm.job-execution.enabled=false")
@ActiveProfiles("dev")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OrderProcessIT extends AbstractCamundaIT {

    private static final String MESSAGE = "orderCreated";

    @Autowired
    private ProcessInstanceService processInstanceService;
    @Autowired
    private WorkflowTaskService workflowTaskService;
    @Autowired
    private TaskService taskService;
    @Autowired
    private RuntimeService runtimeService;

    @Test
    @DisplayName("订单消息启动：并行网关同时生成仓库与财务两个任务，全部完成后实例结束")
    void messageStartsParallelBranches() {
        String orderNo = "ORDER-" + UUID.randomUUID();
        ProcessInstanceView view = processInstanceService.startByMessage(
                MESSAGE, orderNo, Map.of("orderId", orderNo));

        assertThat(view.id()).isNotBlank();
        assertThat(view.businessKey()).isEqualTo(orderNo);

        Task warehouse = findTask(view.id(), "warehouse-check");
        Task finance = findTask(view.id(), "finance-audit");
        assertThat(warehouse).as("仓库任务应生成").isNotNull();
        assertThat(finance).as("财务任务应生成").isNotNull();

        complete("warehouse-check", view.id(), "wh01");
        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceId(view.id()).count())
                .as("只完成一个分支时实例仍在运行")
                .isEqualTo(1);

        complete("finance-audit", view.id(), "fin01");
        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceId(view.id()).count()).isZero();
    }

    @Test
    @DisplayName("同一订单重复投递消息：幂等返回首个实例")
    void messageStartIsIdempotent() {
        String orderNo = "ORDER-" + UUID.randomUUID();
        ProcessInstanceView first = processInstanceService.startByMessage(MESSAGE, orderNo, Map.of("orderId", orderNo));
        ProcessInstanceView second = processInstanceService.startByMessage(MESSAGE, orderNo, Map.of("orderId", orderNo));

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(runtimeService.createProcessInstanceQuery()
                .processInstanceBusinessKey(orderNo).count()).isEqualTo(1);
    }

    private Task findTask(String instanceId, String taskDefinitionKey) {
        return taskService.createTaskQuery()
                .processInstanceId(instanceId)
                .taskDefinitionKey(taskDefinitionKey)
                .singleResult();
    }

    private void complete(String taskDefinitionKey, String instanceId, String userId) {
        Task task = findTask(instanceId, taskDefinitionKey);
        assertThat(task).as("任务 %s 应存在", taskDefinitionKey).isNotNull();
        workflowTaskService.claim(task.getId(), userId);
        workflowTaskService.complete(task.getId(), new CompleteTaskRequest(Map.of(), "处理完成"));
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        register(registry);
    }
}
