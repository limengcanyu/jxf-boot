package org.asura.camunda.process;

import org.asura.camunda.api.dto.ProcessDefinitionView;
import org.asura.camunda.common.exception.BizException;
import org.asura.camunda.common.ErrorCode;
import org.asura.camunda.common.PageResult;
import org.camunda.bpm.engine.RepositoryService;
import org.camunda.bpm.engine.repository.Deployment;
import org.camunda.bpm.engine.repository.ProcessDefinition;
import org.camunda.bpm.engine.repository.ProcessDefinitionQuery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.List;

/**
 * 流程定义管理。流程定义是"代码产物"，生产环境一般由发布流水线部署，
 * 这里的部署/删除接口限定为管理员，且都写审计日志。
 */
@Service
public class ProcessDefinitionService {

    private static final Logger log = LoggerFactory.getLogger(ProcessDefinitionService.class);

    private final RepositoryService repositoryService;

    public ProcessDefinitionService(RepositoryService repositoryService) {
        this.repositoryService = repositoryService;
    }

    public PageResult<ProcessDefinitionView> page(String key, String name, int page, int size) {
        ProcessDefinitionQuery query = repositoryService.createProcessDefinitionQuery();
        if (key != null && !key.isBlank()) {
            query.processDefinitionKey(key);
        }
        if (name != null && !name.isBlank()) {
            query.processDefinitionNameLike("%" + name + "%");
        }
        long total = query.count();
        List<ProcessDefinition> definitions = query.orderByProcessDefinitionKey().asc()
                .listPage(offset(page, size), size);
        return PageResult.of(definitions, total, page, size, this::toView);
    }

    public ProcessDefinitionView latest(String key) {
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionKey(key).latestVersion().singleResult();
        if (definition == null) {
            throw new BizException(ErrorCode.DEFINITION_NOT_FOUND, key);
        }
        return toView(definition);
    }

    public void suspend(String definitionId) {
        repositoryService.suspendProcessDefinitionById(definitionId, true, null);
        log.info("流程定义已挂起 id={}", definitionId);
    }

    public void activate(String definitionId) {
        repositoryService.activateProcessDefinitionById(definitionId, true, null);
        log.info("流程定义已激活 id={}", definitionId);
    }

    /**
     * 从 classpath 部署单个 BPMN（示例用途；生产建议用发布包整体部署并做版本校验）。
     */
    public String deployFromClasspath(String resource, String deploymentName) {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new BizException(ErrorCode.INVALID_ARGUMENT, "classpath 资源不存在: " + resource);
            }
            Deployment deployment = repositoryService.createDeployment()
                    .name(deploymentName == null ? resource : deploymentName)
                    .addInputStream(resource, input)
                    .deploy();
            log.info("流程部署完成 id={} resource={}", deployment.getId(), resource);
            return deployment.getId();
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.ENGINE_ERROR, "部署失败: " + e.getMessage());
        }
    }

    public void deleteDeployment(String deploymentId, boolean cascade) {
        repositoryService.deleteDeployment(deploymentId, cascade);
        log.warn("流程部署已删除 id={} cascade={}", deploymentId, cascade);
    }

    private ProcessDefinitionView toView(ProcessDefinition d) {
        return new ProcessDefinitionView(d.getId(), d.getKey(), d.getName(), d.getVersion(),
                d.isSuspended(), d.getDeploymentId(), d.getResourceName());
    }

    static int offset(int page, int size) {
        return Math.max(page - 1, 0) * size;
    }
}
