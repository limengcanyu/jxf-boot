package org.asura.ai.alibaba.service.impl;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.AgentInfoResponse;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.service.AgentService;
import org.asura.ai.alibaba.service.ChatService;
import org.asura.ai.alibaba.service.VectorStoreService;
import org.asura.ai.alibaba.util.Calculator;
import org.springframework.stereotype.Service;

/**
 * 智能代理实现。
 *
 * <p>所谓"工具调用"是关键词路由，不是模型自主决策——这一点在 {@code /info} 里明说。
 * 三个工具里只有两个是真算的：
 * <ul>
 *   <li>{@code calculator}：{@link Calculator} 真求值；</li>
 *   <li>{@code vector_search}：真检索，命中带相似度；</li>
 *   <li>{@code weather}：<b>假数据</b>，没有接气象服务，返回文案里直接标注。</li>
 * </ul>
 * 原实现的天气工具返回 {@code "Sunny, 25 degrees Celsius"}，中文提问回英文，
 * 也没有任何"这是模拟"的提示，读代码的人会以为真调了接口。
 */
@Slf4j
@Service
public class AgentServiceImpl implements AgentService {

    /** 从自然语言里抠表达式，允许前导负号与连续运算。 */
    private static final Pattern EXPRESSION = Pattern.compile("[-+]?[0-9.]+(?:\\s*[+\\-*/]\\s*[-+]?[0-9.]+)+");
    private static final Pattern DATE_LIKE = Pattern.compile("\\d{4}[/-]\\d{1,2}[/-]\\d{1,2}");
    private static final Pattern TIME_LIKE = Pattern.compile("\\d{1,2}:\\d{2}");

    private static final List<String> CITIES = List.of("北京", "上海", "广州", "深圳", "杭州", "成都", "武汉", "西安");
    private static final List<String> SEARCH_NOISE = List.of("搜索", "查找", "检索", "资料", "文档", "知识", "关于", "一下");
    private static final String DEFAULT_NAMESPACE = "default";

    private final ChatService chatService;
    private final VectorStoreService vectorStoreService;
    /** 对外展示的版本号：来自 asura.ai.version，落版时由 Maven 资源过滤注入，不在这里写死 */
    private final AiProperties properties;

    public AgentServiceImpl(ChatService chatService, VectorStoreService vectorStoreService, AiProperties properties) {
        this.chatService = chatService;
        this.vectorStoreService = vectorStoreService;
        this.properties = properties;
    }

    @Override
    public String chat(String message, String conversationId) {
        return chatService
                .chatWithMemory(new ChatRequest(message, null, null, null, conversationId), conversationId, false)
                .content();
    }

    @Override
    public String chatWithTools(String message, String conversationId) {
        Optional<String> toolResult = route(message);
        if (toolResult.isPresent()) {
            log.debug("[AGENT] 命中工具，直接返回结果");
            return toolResult.get();
        }
        return chat(message, conversationId);
    }

    @Override
    public AgentInfoResponse getAgentInfo() {
        return new AgentInfoResponse(
                "Asura AI Agent",
                properties.version(),
                "基于 Spring AI 的演示代理：关键词路由 + 本地工具，工具结果不经过模型改写",
                List.of(
                        new AgentInfoResponse.Capability("对话", "AVAILABLE", "依赖 AI_DASHSCOPE_API_KEY，未配置时返回 503"),
                        new AgentInfoResponse.Capability("工具调用", "AVAILABLE", "关键词路由，非模型自主决策"),
                        new AgentInfoResponse.Capability("向量检索", "AVAILABLE", "本地哈希向量 + 余弦相似度"),
                        new AgentInfoResponse.Capability("对话记忆", "AVAILABLE", "Redis，不可用时降级内存"),
                        new AgentInfoResponse.Capability("多模态（图片/语音）", "NOT_IMPLEMENTED", "接口返回 501")
                ),
                List.of(
                        new AgentInfoResponse.Tool("weather", "按城市返回天气", true),
                        new AgentInfoResponse.Tool("calculator", "四则运算与括号", false),
                        new AgentInfoResponse.Tool("vector_search", "余弦相似度检索", false)
                ));
    }

    private Optional<String> route(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        String lower = message.toLowerCase(Locale.ROOT);

        if (containsAny(lower, "天气", "气温", "温度", "气候", "weather", "temperature", "climate")) {
            return Optional.of(weather(message));
        }
        if (containsAny(lower, "计算", "帮我算", "算一下", "算一算", "算算", "等于", "calculate", "compute", "math")) {
            return Optional.of(calculate(message));
        }
        if (containsAny(lower, "搜索", "查找", "检索", "文档", "知识", "search", "find", "document")) {
            return Optional.of(vectorSearch(message));
        }
        return Optional.empty();
    }

    private String weather(String message) {
        String city = CITIES.stream().filter(message::contains).findFirst().orElse("北京");
        log.debug("[AGENT] weather 工具（模拟数据）: city={}", city);
        return "%s 当前天气：晴，25℃（示例数据，未接入真实气象服务）".formatted(city);
    }

    private String calculate(String message) {
        log.debug("[AGENT] calculator 工具: message={}", message);
        String expression = extractExpression(message);
        if (expression == null) {
            return "没有从消息里找到可计算的表达式，请给出形如 (1+2)*3 的算式";
        }
        try {
            double value = Calculator.evaluate(expression);
            return "%s = %s".formatted(expression, formatNumber(value));
        } catch (IllegalArgumentException e) {
            return "无法计算 %s：%s".formatted(expression, e.getMessage());
        }
    }

    private String vectorSearch(String message) {
        String query = extractQuery(message);
        log.debug("[AGENT] vector_search 工具: query={}", query);
        List<VectorMatch> matches = vectorStoreService.search(DEFAULT_NAMESPACE, query, 3);
        if (matches.isEmpty()) {
            return "向量库里没有匹配「%s」的文档".formatted(query);
        }
        StringBuilder builder = new StringBuilder("命中最相关的 %d 条文档：\n".formatted(matches.size()));
        for (int i = 0; i < matches.size(); i++) {
            VectorMatch match = matches.get(i);
            builder.append("%d. [%.3f] %s\n".formatted(i + 1, match.score(), match.content()));
        }
        return builder.toString().stripTrailing();
    }

    private String extractExpression(String message) {
        String sanitized = DATE_LIKE.matcher(TIME_LIKE.matcher(message).replaceAll(" ")).replaceAll(" ");
        Matcher matcher = EXPRESSION.matcher(sanitized);
        String best = null;
        while (matcher.find()) {
            // EXPRESSION 最短匹配是 "1+1"（三个字符），不需要再挡长度过短的候选
            String candidate = matcher.group().trim();
            if (best == null || candidate.length() > best.length()) {
                best = candidate;
            }
        }
        return best;
    }

    private String extractQuery(String message) {
        String query = message;
        for (String noise : SEARCH_NOISE) {
            query = query.replace(noise, "");
        }
        query = query.trim();
        return query.isEmpty() ? message.trim() : query;
    }

    private boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private String formatNumber(double value) {
        if (value == Math.rint(value) && !Double.isInfinite(value)) {
            long asLong = (long) value;
            // 超出 long 范围时 (long) 会静默饱和成 Long.MAX_VALUE，输出一个错得离谱的整数。
            // 只有"转过去再转回来还是同一个值"才走整数形式。
            if (asLong == value) {
                return String.valueOf(asLong);
            }
        }
        return String.valueOf(value);
    }
}