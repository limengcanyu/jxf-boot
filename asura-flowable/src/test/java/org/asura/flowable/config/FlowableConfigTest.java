package org.asura.flowable.config;

import org.flowable.spring.SpringProcessEngineConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 流程图字体：首选可用就用首选，否则回退，再不行兜底 SansSerif。
 * 这三条分支分别对应"本机有宋体""Linux 容器没有宋体但有 SansSerif""字体列表被裁剪"。
 */
class FlowableConfigTest {

    @Test
    @DisplayName("首选字体存在：三个字体属性都设成首选")
    void preferredFontAvailable() {
        FlowableProperties properties = new FlowableProperties();
        properties.getDiagram().setFontFamily("SansSerif");
        properties.getDiagram().setFallbackFontFamily("Dialog");
        SpringProcessEngineConfiguration configuration = mock(SpringProcessEngineConfiguration.class);

        new FlowableConfig(properties).configure(configuration);

        verify(configuration).setActivityFontName("SansSerif");
        verify(configuration).setLabelFontName("SansSerif");
        verify(configuration).setAnnotationFontName("SansSerif");
    }

    @Test
    @DisplayName("首选不存在：回退到 fallback")
    void fallbackWhenPreferredMissing() {
        FlowableProperties properties = new FlowableProperties();
        properties.getDiagram().setFontFamily("NoSuchFontXYZ");
        properties.getDiagram().setFallbackFontFamily("SansSerif");
        SpringProcessEngineConfiguration configuration = mock(SpringProcessEngineConfiguration.class);

        new FlowableConfig(properties).configure(configuration);

        verify(configuration).setActivityFontName("SansSerif");
    }

    @Test
    @DisplayName("首选与回退都不存在：兜底 SansSerif")
    void finalFallback() {
        FlowableProperties properties = new FlowableProperties();
        properties.getDiagram().setFontFamily("NoSuchFontXYZ");
        properties.getDiagram().setFallbackFontFamily("AnotherMissingFont");
        SpringProcessEngineConfiguration configuration = mock(SpringProcessEngineConfiguration.class);

        new FlowableConfig(properties).configure(configuration);

        verify(configuration).setLabelFontName("SansSerif");
    }
}