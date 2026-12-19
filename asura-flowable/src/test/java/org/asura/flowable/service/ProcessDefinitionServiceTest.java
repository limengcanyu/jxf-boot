package org.asura.flowable.service;

import org.asura.flowable.converter.WorkflowViewConverter;
import org.asura.flowable.exception.InvalidRequestException;
import org.asura.flowable.exception.ProcessDefinitionNotFoundException;
import org.asura.flowable.exception.WorkflowException;
import org.asura.flowable.web.dto.DeployProcessRequest;
import org.asura.flowable.web.dto.PageResult;
import org.asura.flowable.web.dto.ProcessDefinitionView;
import org.flowable.common.engine.api.FlowableException;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.repository.Deployment;
import org.flowable.engine.repository.DeploymentBuilder;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.repository.ProcessDefinitionQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程定义服务，BPMN 解析走真实解析器（不依赖引擎）。
 *
 * <p>部署这条路径的关键是"先解析再落库"：脏 XML 直接交给 engine 部署，
 * 会在库里留下一个空 Deployment，按 deploymentId 再也查不到定义。
 */
class ProcessDefinitionServiceTest {

    private static final String VALID_BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         targetNamespace="http://asura.demo">
              <process id="leave" name="请假" isExecutable="true">
                <startEvent id="start"/>
                <sequenceFlow id="f1" sourceRef="start" targetRef="end"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    private static final String NOT_EXECUTABLE_BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         targetNamespace="http://asura.demo">
              <process id="leave" name="请假" isExecutable="false">
                <startEvent id="start"/>
                <endEvent id="end"/>
              </process>
            </definitions>
            """;

    private static final String NO_PROCESS_BPMN = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         targetNamespace="http://asura.demo"/>
            """;

    private final RepositoryService repositoryService = mock(RepositoryService.class);
    private final WorkflowViewConverter converter = mock(WorkflowViewConverter.class);
    private final ProcessDefinitionService service =
            new ProcessDefinitionService(repositoryService, converter);

    private ProcessDefinitionQuery query;

    private static ProcessDefinitionView view(String id, boolean suspended) {
        return new ProcessDefinitionView(id, "leave", "请假", 1, null, "dep-1",
                "leave.bpmn20.xml", suspended, Instant.parse("2026-01-01T00:00:00Z"));
    }

    private static ProcessDefinition definition(String id, boolean suspended) {
        ProcessDefinition d = mock(ProcessDefinition.class);
        when(d.getId()).thenReturn(id);
        when(d.isSuspended()).thenReturn(suspended);
        return d;
    }

    @BeforeEach
    void setUp() {
        query = mock(ProcessDefinitionQuery.class, RETURNS_SELF);
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(query);
    }

    @Test
    @DisplayName("列表查询带 key 过滤，分页参数越界直接拒")
    void queryWithKeyAndPaging() {
        when(query.count()).thenReturn(2L);
        ProcessDefinition d = definition("pd-1", false);
        when(query.listPage(0, 10)).thenReturn(List.of(d));
        when(converter.toView(d)).thenReturn(view("pd-1", false));

        PageResult<ProcessDefinitionView> page = service.query("leave", 1, 10);

        verify(query).processDefinitionKey("leave");
        assertThat(page.content()).hasSize(1);
        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.last()).isTrue();

        assertThatThrownBy(() -> service.query("leave", 1, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("key 为空时不加过滤")
    void queryWithoutKey() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(anyInt(), anyInt())).thenReturn(List.of());

        service.query(" ", 1, 10);

        verify(query, never()).processDefinitionKey(anyString());
    }

    @Test
    @DisplayName("按 id 查不到报 ProcessDefinitionNotFoundException")
    void getMissing() {
        when(query.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.get("nope"))
                .isInstanceOf(ProcessDefinitionNotFoundException.class)
                .hasMessageContaining("nope");
    }

    @Test
    @DisplayName("合法 BPMN 部署后返回本次部署产生的第一个定义")
    void deployValidBpmn() {
        DeploymentBuilder builder = mock(DeploymentBuilder.class, RETURNS_SELF);
        Deployment deployment = mock(Deployment.class);
        when(deployment.getId()).thenReturn("dep-1");
        when(builder.deploy()).thenReturn(deployment);
        when(repositoryService.createDeployment()).thenReturn(builder);

        ProcessDefinition d = definition("pd-1", false);
        when(query.deploymentId("dep-1")).thenReturn(query);
        when(query.list()).thenReturn(List.of(d));
        when(converter.toView(d)).thenReturn(view("pd-1", false));

        ProcessDefinitionView result = service.deploy(new DeployProcessRequest("请假流程", VALID_BPMN));

        assertThat(result.processDefinitionId()).isEqualTo("pd-1");
        verify(builder).addString("请假流程.bpmn20.xml", VALID_BPMN);
    }

    @Test
    @DisplayName("脏 XML 在解析阶段就拒，不会在库里留空 Deployment")
    void deployRejectsBrokenXml() {
        assertThatThrownBy(() -> service.deploy(new DeployProcessRequest("x", "<definitions>这不是XML")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("BPMN 解析失败");

        verify(repositoryService, never()).createDeployment();
    }

    @Test
    @DisplayName("没有 process 元素报“找不到主流程定义”")
    void deployRejectsMissingProcess() {
        assertThatThrownBy(() -> service.deploy(new DeployProcessRequest("x", NO_PROCESS_BPMN)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("主流程");
    }

    @Test
    @DisplayName("有 process 但 isExecutable=false 同样拒绝，否则部署成功却起不了流程")
    void deployRejectsNonExecutable() {
        assertThatThrownBy(() -> service.deploy(new DeployProcessRequest("x", NOT_EXECUTABLE_BPMN)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("isExecutable");

        verify(repositoryService, never()).createDeployment();
    }

    @Test
    @DisplayName("引擎部署失败翻成 400，而不是 500")
    void deployFailureBecomesBadRequest() {
        when(repositoryService.createDeployment()).thenThrow(new FlowableException("db down"));

        assertThatThrownBy(() -> service.deploy(new DeployProcessRequest("x", VALID_BPMN)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("流程部署失败");
    }

    @Test
    @DisplayName("部署完按 deploymentId 查不到定义 → 400，提示缺 isExecutable")
    void deployWithoutResultingDefinition() {
        DeploymentBuilder builder = mock(DeploymentBuilder.class, RETURNS_SELF);
        Deployment deployment = mock(Deployment.class);
        when(deployment.getId()).thenReturn("dep-1");
        when(builder.deploy()).thenReturn(deployment);
        when(repositoryService.createDeployment()).thenReturn(builder);
        when(query.deploymentId("dep-1")).thenReturn(query);
        when(query.list()).thenReturn(List.of());

        assertThatThrownBy(() -> service.deploy(new DeployProcessRequest("x", VALID_BPMN)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("isExecutable");
    }

    @Test
    @DisplayName("重复挂起报 409，真挂起才调引擎")
    void suspendGuardsState() {
        ProcessDefinition suspended = definition("pd-1", true);
        when(query.singleResult()).thenReturn(suspended);
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(query);

        assertThatThrownBy(() -> service.suspend("pd-1"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode())
                        .isEqualTo("DEFINITION_ALREADY_SUSPENDED"));
        verify(repositoryService, never()).suspendProcessDefinitionById(anyString(), any(Boolean.class), any());

        ProcessDefinition active = definition("pd-2", false);
        when(query.singleResult()).thenReturn(active);
        service.suspend("pd-2");
        verify(repositoryService).suspendProcessDefinitionById(eq("pd-2"), eq(true), eq(null));
    }

    @Test
    @DisplayName("激活非挂起状态报 409，挂起状态才调引擎")
    void activateGuardsState() {
        ProcessDefinition notSuspended = definition("pd-1", false);
        when(query.singleResult()).thenReturn(notSuspended);

        assertThatThrownBy(() -> service.activate("pd-1"))
                .isInstanceOf(WorkflowException.class)
                .satisfies(e -> assertThat(((WorkflowException) e).getCode())
                        .isEqualTo("DEFINITION_NOT_SUSPENDED"));
        verify(repositoryService, never()).activateProcessDefinitionById(anyString(), any(Boolean.class), any());

        ProcessDefinition paused = definition("pd-2", true);
        when(query.singleResult()).thenReturn(paused);
        service.activate("pd-2");
        verify(repositoryService).activateProcessDefinitionById(eq("pd-2"), eq(true), eq(null));
    }

    @Test
    @DisplayName("按 id 取定义：存在时转成视图")
    void getById() {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(query.singleResult()).thenReturn(definition);
        ProcessDefinitionView view = new ProcessDefinitionView(
                "pd-1", "leave", "请假流程", 1, null, "dep-1", "leave.bpmn20.xml", false, null);
        when(converter.toView(definition)).thenReturn(view);

        assertThat(service.get("pd-1")).isEqualTo(view);
    }
}
