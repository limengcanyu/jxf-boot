package org.asura.flowable.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置默认值：字体、回退字体、缩放比例都要有可用的默认值，
 * 缺一个在无中文字体的机器上就直接出方框。
 */
class FlowablePropertiesTest {

    @Test
    @DisplayName("默认值：宋体 / SansSerif / 1.0")
    void defaults() {
        FlowableProperties.Diagram diagram = new FlowableProperties().getDiagram();

        assertThat(diagram.getFontFamily()).isEqualTo("宋体");
        assertThat(diagram.getFallbackFontFamily()).isEqualTo("SansSerif");
        assertThat(diagram.getScaleFactor()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("setter 全部生效")
    void setters() {
        FlowableProperties.Diagram diagram = new FlowableProperties().getDiagram();

        diagram.setFontFamily("微软雅黑");
        diagram.setFallbackFontFamily("Dialog");
        diagram.setScaleFactor(2.5);

        assertThat(diagram.getFontFamily()).isEqualTo("微软雅黑");
        assertThat(diagram.getFallbackFontFamily()).isEqualTo("Dialog");
        assertThat(diagram.getScaleFactor()).isEqualTo(2.5);
    }
}
