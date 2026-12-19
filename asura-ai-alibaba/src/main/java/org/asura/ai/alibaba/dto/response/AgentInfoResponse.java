package org.asura.ai.alibaba.dto.response;

import java.util.List;

/**
 * 智能代理自述。
 *
 * <p>每条能力都带 {@code mock} 标记：动手之前 caller 就能知道哪些是真功能、哪些只是演示。
 * 原来的实现里"天气"返回一句固定英文，"多模态支持"则根本没有对应接口。
 *
 * @param name         名称
 * @param version      版本
 * @param description  描述
 * @param capabilities 能力清单
 * @param tools        工具清单
 */
public record AgentInfoResponse(
        String name,
        String version,
        String description,
        List<Capability> capabilities,
        List<Tool> tools) {

    /**
     * @param name   能力名
     * @param status 状态：AVAILABLE / MOCK / NOT_IMPLEMENTED
     * @param note   说明
     */
    public record Capability(String name, String status, String note) {
    }

    /**
     * @param name        工具名
     * @param description 描述
     * @param mock        是否返回模拟数据
     */
    public record Tool(String name, String description, boolean mock) {
    }
}
