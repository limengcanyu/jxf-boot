package org.asura.camunda.process;

import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.ProcessDefinitionView;
import org.asura.camunda.dto.PageResult;
import org.asura.camunda.exception.BizException;
import org.camunda.bpm.engine.ProcessEngineException;
import org.camunda.bpm.engine.RepositoryService;
import org.camunda.bpm.engine.repository.Deployment;
import org.camunda.bpm.engine.repository.DeploymentBuilder;
import org.camunda.bpm.engine.repository.DeploymentQuery;
import org.camunda.bpm.engine.repository.ProcessDefinition;
import org.camunda.bpm.engine.repository.ProcessDefinitionQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * 流程定义服务：分页映射、最新版本查找、挂起/激活/删除透传、classpath 部署的三种失败。
 * 全部 mock RepositoryService，不启流程引擎。
 */
class ProcessDefinitionServiceTest {

    private RepositoryService repositoryService;
    private ProcessDefinitionQuery query;
    private ProcessDefinitionService service;

    @BeforeEach
    void setUp() {
        repositoryService = mock(RepositoryService.class);
        query = mock(ProcessDefinitionQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(repositoryService.createProcessDefinitionQuery()).thenReturn(query);
        service = new ProcessDefinitionService(repositoryService);
    }

    @Test
    @DisplayName("分页：key/name 过滤、下标换算、实体映射到视图")
    void pageFiltersAndMaps() {
        ProcessDefinition definition = definition("leaveApproval:1:1", "leaveApproval", "请假审批", 3);
        when(query.count()).thenReturn(21L);
        when(query.listPage(20, 10)).thenReturn(List.of(definition));

        PageResult<ProcessDefinitionView> result = service.page("leaveApproval", "请假", 3, 10);

        assertThat(result.total()).isEqualTo(21);
        assertThat(result.items()).hasSize(1);
        assertThat(result.items().getFirst().key()).isEqualTo("leaveApproval");
        assertThat(result.items().getFirst().suspended()).isFalse();
        verify(query).processDefinitionKey("leaveApproval");
        verify(query).processDefinitionNameLike("%请假%");
        verify(query).orderByProcessDefinitionKey();
    }

    @Test
    @DisplayName("分页：空串与 null 都不加过滤条件")
    void pageSkipsBlankFilters() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(0, 20)).thenReturn(List.of());

        PageResult<ProcessDefinitionView> result = service.page(" ", "", 1, 20);

        assertThat(result.items()).isEmpty();
        assertThat(result.page()).isEqualTo(1);
        verify(query, org.mockito.Mockito.never()).processDefinitionKey(anyString());
        verify(query, org.mockito.Mockito.never()).processDefinitionNameLike(anyString());
    }

    @Test
    @DisplayName("分页：key/name 都不传时（null）不加过滤条件")
    void pageWithNullFilters() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(0, 20)).thenReturn(List.of());

        service.page(null, null, 1, 20);

        verify(query, org.mockito.Mockito.never()).processDefinitionKey(anyString());
        verify(query, org.mockito.Mockito.never()).processDefinitionNameLike(anyString());
    }

    @Test
    @DisplayName("offset：page<=1 都落到 0，避免负数下标")
    void offsetClampsAtZero() {
        assertThat(ProcessDefinitionService.offset(0, 20)).isZero();
        assertThat(ProcessDefinitionService.offset(1, 20)).isZero();
        assertThat(ProcessDefinitionService.offset(4, 25)).isEqualTo(75);
    }

    @Test
    @DisplayName("offset：超大页码不能溢出成负数（负 firstResult 会让引擎抛异常变成 500）")
    void offsetDoesNotOverflow() {
        assertThat(ProcessDefinitionService.offset(2_000_000_000, 100)).isEqualTo(Integer.MAX_VALUE);
        assertThat(ProcessDefinitionService.offset(Integer.MIN_VALUE, 100)).isZero();
    }

    @Test
    @DisplayName("latest：找不到抛 404 语义的 BizException")
    void latestNotFound() {
        when(query.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.latest("nope"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("流程定义不存在")
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.DEFINITION_NOT_FOUND));
    }

    @Test
    @DisplayName("latest：命中返回视图，并限定 latestVersion")
    void latestReturnsView() {
        ProcessDefinition latest = definition("leaveApproval:2:2", "leaveApproval", "请假审批", 2);
        when(query.singleResult()).thenReturn(latest);

        ProcessDefinitionView view = service.latest("leaveApproval");

        assertThat(view.version()).isEqualTo(2);
        verify(query).latestVersion();
    }

    @Test
    @DisplayName("挂起/激活/删除部署都透传引擎，cascade 原样传递")
    void lifecycleCallsPassThrough() {
        ProcessDefinition deployed = definition("leaveApproval:1:1", "leaveApproval", "请假审批", 1);
        when(query.singleResult()).thenReturn(deployed);
        DeploymentQuery deploymentQuery = mock(DeploymentQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(repositoryService.createDeploymentQuery()).thenReturn(deploymentQuery);
        when(deploymentQuery.singleResult()).thenReturn(mock(Deployment.class));

        service.suspend("leaveApproval:1:1");
        service.activate("leaveApproval:1:1");
        service.deleteDeployment("dep-1", true);

        verify(repositoryService).suspendProcessDefinitionById("leaveApproval:1:1", true, null);
        verify(repositoryService).activateProcessDefinitionById("leaveApproval:1:1", true, null);
        verify(repositoryService).deleteDeployment("dep-1", true);
    }

    @Test
    @DisplayName("挂起/激活/删除部署的 id 不存在：404，不把引擎的静默成功当成功")
    void lifecycleRejectsMissingTarget() {
        when(query.singleResult()).thenReturn(null);
        DeploymentQuery deploymentQuery = mock(DeploymentQuery.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(repositoryService.createDeploymentQuery()).thenReturn(deploymentQuery);
        when(deploymentQuery.singleResult()).thenReturn(null);

        assertThatThrownBy(() -> service.suspend("ghost"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.DEFINITION_NOT_FOUND));
        assertThatThrownBy(() -> service.activate("ghost")).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.deleteDeployment("dep-ghost", false)).isInstanceOf(BizException.class);

        verify(repositoryService, org.mockito.Mockito.never())
                .suspendProcessDefinitionById(anyString(), org.mockito.ArgumentMatchers.anyBoolean(),
                        org.mockito.ArgumentMatchers.any());
        verify(repositoryService, org.mockito.Mockito.never())
                .deleteDeployment(anyString(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    @DisplayName("classpath 部署：返回 deploymentId，名字缺省用资源路径")
    void deployFromClasspath() {
        DeploymentBuilder builder = mock(DeploymentBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        Deployment deployment = mock(Deployment.class);
        when(deployment.getId()).thenReturn("dep-9");
        when(repositoryService.createDeployment()).thenReturn(builder);
        when(builder.deploy()).thenReturn(deployment);

        String id = service.deployFromClasspath("processes/leave-approval.bpmn", null);

        assertThat(id).isEqualTo("dep-9");
        verify(builder).name("processes/leave-approval.bpmn");
        verify(builder).addInputStream(anyString(), any());
    }

    @Test
    @DisplayName("classpath 资源不存在：400，而不是 NPE")
    void deployMissingResource() {
        assertThatThrownBy(() -> service.deployFromClasspath("processes/nope.bpmn", "x"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("classpath 资源不存在")
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.INVALID_ARGUMENT));
    }

    @Test
    @DisplayName("部署时引擎异常：翻成 ENGINE_ERROR，保留原因摘要")
    void deployEngineFailure() {
        DeploymentBuilder builder = mock(DeploymentBuilder.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_SELF));
        when(repositoryService.createDeployment()).thenReturn(builder);
        when(builder.deploy()).thenThrow(new ProcessEngineException("bpmn 解析失败"));

        assertThatThrownBy(() -> service.deployFromClasspath("processes/leave-approval.bpmn", "x"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("部署失败")
                .satisfies(ex -> assertThat(((BizException) ex).getErrorCode()).isEqualTo(ErrorCode.ENGINE_ERROR));
    }

    private static ProcessDefinition definition(String id, String key, String name, int version) {
        ProcessDefinition definition = mock(ProcessDefinition.class);
        when(definition.getId()).thenReturn(id);
        when(definition.getKey()).thenReturn(key);
        when(definition.getName()).thenReturn(name);
        when(definition.getVersion()).thenReturn(version);
        when(definition.isSuspended()).thenReturn(false);
        when(definition.getDeploymentId()).thenReturn("dep-1");
        when(definition.getResourceName()).thenReturn("processes/leave-approval.bpmn");
        return definition;
    }

    @Test
    @DisplayName("分页：name 里的 % 与 _ 是字面量，否则 ?name=% 会返回全部流程定义")
    void pageEscapesNameWildcards() {
        when(query.count()).thenReturn(0L);
        when(query.listPage(0, 10)).thenReturn(List.of());

        service.page(null, "50%_a\\b", 1, 10);

        verify(query).processDefinitionNameLike("%50\\%\\_a\\\\b%");
    }
}