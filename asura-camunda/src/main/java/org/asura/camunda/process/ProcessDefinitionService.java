package org.asura.camunda.process;

import org.asura.camunda.dto.ProcessDefinitionView;
import org.asura.camunda.exception.BizException;
import org.asura.camunda.ErrorCode;
import org.asura.camunda.dto.PageResult;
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
            query.processDefinitionNameLike("%" + escapeLike(name.trim()) + "%");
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
        requireDefinition(definitionId);
        repositoryService.suspendProcessDefinitionById(definitionId, true, null);
        log.info("流程定义已挂起 id={}", definitionId);
    }

    public void activate(String definitionId) {
        requireDefinition(definitionId);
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
        requireDeployment(deploymentId);
        repositoryService.deleteDeployment(deploymentId, cascade);
        log.warn("流程部署已删除 id={} cascade={}", deploymentId, cascade);
    }

    /**
     * 管理动作先确认定义/部署真的存在。
     *
     * <p>引擎的 {@code suspendProcessDefinitionById("no-such")} 与 {@code activate...} 对不存在的 id
     * 同样是<b>静默成功</b>：不抛异常，接口返回 200。管理员以为挂起了某个版本，实际什么都没发生，
     * 而且这个"成功"无法从返回体里看出来。
     */
    private ProcessDefinition requireDefinition(String definitionId) {
        ProcessDefinition definition = repositoryService.createProcessDefinitionQuery()
                .processDefinitionId(definitionId).singleResult();
        if (definition == null) {
            throw new BizException(ErrorCode.DEFINITION_NOT_FOUND, definitionId);
        }
        return definition;
    }

    private void requireDeployment(String deploymentId) {
        if (repositoryService.createDeploymentQuery().deploymentId(deploymentId).singleResult() == null) {
            throw new BizException(ErrorCode.DEFINITION_NOT_FOUND, "deployment=" + deploymentId);
        }
    }

    private ProcessDefinitionView toView(ProcessDefinition d) {
        return new ProcessDefinitionView(d.getId(), d.getKey(), d.getName(), d.getVersion(),
                d.isSuspended(), d.getDeploymentId(), d.getResourceName());
    }

    /**
     * page 从 1 开始换算成引擎要的 firstResult。
     *
     * <p>用 long 先算再夹到 {@link Integer#MAX_VALUE}：{@code page=2_000_000_000, size=100}
     * 在 int 上会溢出成负数，引擎拿到负的 firstResult 直接抛异常，调用方看到 500，
     * 实际只是页码填得离谱，应该返回空页。
     */
    /**
     * 把 LIKE 里的元字符转义成字面量。
     *
     * <p>不转义时 {@code ?name=%} 会返回全部流程定义、{@code ?name=_} 匹配任意单字，
     * 调用方以为按名字筛过了。MySQL 未指定 {@code ESCAPE} 时默认转义符就是反斜杠，SQL 不用改。
     */
    static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    static int offset(int page, int size) {
        long first = (Math.max(page, 1) - 1L) * Math.max(size, 0);
        return (int) Math.min(first, Integer.MAX_VALUE);
    }
}
