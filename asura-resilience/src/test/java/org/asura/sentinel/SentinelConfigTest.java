package org.asura.sentinel;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRule;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 规则是"裸写"在代码里的（setCount(2)），写错了不会有任何编译期提示——
 * 表现只是限流不生效或一上来就全拒。所以这里把数值钉住。
 */
class SentinelConfigTest {

    @AfterEach
    void clearRules() {
        // Sentinel 的规则是全局静态的，清掉避免影响同 JVM 里的其它用例
        FlowRuleManager.loadRules(List.of());
        DegradeRuleManager.loadRules(List.of());
    }

    @Test
    @DisplayName("sayHello 是 QPS=2 的限流规则")
    void loadsFlowRule() {
        invokeInit();

        List<FlowRule> rules = FlowRuleManager.getRules();
        assertThat(rules).hasSize(1);
        FlowRule rule = rules.get(0);
        assertThat(rule.getResource()).isEqualTo("sayHello");
        assertThat(rule.getGrade()).isEqualTo(RuleConstant.FLOW_GRADE_QPS);
        assertThat(rule.getCount()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("circuitBreaker 是异常数降级：2 次异常、窗口 1 秒")
    void loadsDegradeRule() {
        invokeInit();

        List<DegradeRule> rules = DegradeRuleManager.getRules();
        assertThat(rules).hasSize(1);
        DegradeRule rule = rules.get(0);
        assertThat(rule.getResource()).isEqualTo("circuitBreaker");
        assertThat(rule.getGrade()).isEqualTo(RuleConstant.DEGRADE_GRADE_EXCEPTION_COUNT);
        assertThat(rule.getCount()).isEqualTo(2.0);
        assertThat(rule.getTimeWindow()).isEqualTo(1);
    }

    @Test
    @DisplayName("初始化会覆盖旧规则，而不是累加——重复执行不该出现两条 sayHello")
    void initIsIdempotent() {
        invokeInit();
        invokeInit();

        assertThat(FlowRuleManager.getRules()).hasSize(1);
        assertThat(DegradeRuleManager.getRules()).hasSize(1);
    }

    @Test
    @DisplayName("@SentinelResource 注解要靠切面才能生效：Bean 必须真的建出来")
    void resourceAspectBeanIsCreated() {
        assertThat(new SentinelConfig().sentinelResourceAspect()).isNotNull();
    }

    private void invokeInit() {
        SentinelConfig config = new SentinelConfig();
        // @PostConstruct 方法是 private，生产由容器调用；这里反射直接触发
        ReflectionTestUtils.invokeMethod(config, "initFlowRules");
    }
}
