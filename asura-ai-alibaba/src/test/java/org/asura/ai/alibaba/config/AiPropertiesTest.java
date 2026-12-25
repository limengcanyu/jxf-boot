package org.asura.ai.alibaba.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 配置默认值。
 *
 * <p>这几个默认值不是装饰：{@code memory.maxHistory} 决定丢多少历史，
 * {@code vector.dimension} 决定向量长度——写错会出现"改了配置但向量维度没变"、
 * 或者"以为能留 50 条实际只留 0 条"这种查很久的问题。三条兜底都要断言。</p>
 */
class AiPropertiesTest {

    @Test
    @DisplayName("全空：版本 unknown，记忆 50 条，向量 256 维")
    void defaultsEverythingWhenAbsent() {
        AiProperties properties = new AiProperties(null, null, null);

        assertThat(properties.version()).isEqualTo("unknown");
        assertThat(properties.memory().maxHistory()).isEqualTo(50);
        assertThat(properties.vector().dimension()).isEqualTo(256);
    }

    @Test
    @DisplayName("空白版本号、非正的条数与维度都按下限兜底")
    void sanitizesInvalidValues() {
        AiProperties properties = new AiProperties("   ", new AiProperties.Memory(0), new AiProperties.Vector(-8));

        assertThat(properties.version()).isEqualTo("unknown");
        assertThat(properties.memory().maxHistory()).isEqualTo(50);
        assertThat(properties.vector().dimension()).isEqualTo(256);
    }

    @Test
    @DisplayName("维度写成 0 这种边界值也要兜底成 256，不能留 0 维向量")
    void zeroDimensionFallsBack() {
        // 0 维会让 floorMod(hash, 0) 直接抛 ArithmeticException；边界必须包含 0 本身
        assertThat(new AiProperties.Vector(0).dimension()).isEqualTo(256);
        assertThat(new AiProperties.Memory(0).maxHistory()).isEqualTo(50);
    }

    @Test
    @DisplayName("配了值就原样生效，不被兜底覆盖")
    void keepsConfiguredValues() {
        AiProperties properties = new AiProperties("1.1.0", new AiProperties.Memory(20), new AiProperties.Vector(128));

        assertThat(properties.version()).isEqualTo("1.1.0");
        assertThat(properties.memory().maxHistory()).isEqualTo(20);
        assertThat(properties.vector().dimension()).isEqualTo(128);
    }
}