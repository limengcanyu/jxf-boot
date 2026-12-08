package org.asura.flowable.config;

import org.flowable.spring.SpringProcessEngineConfiguration;
import org.flowable.spring.boot.EngineConfigurationConfigurer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.awt.GraphicsEnvironment;
import java.util.Set;

/**
 * 流程引擎配置。
 *
 * <p>这里只做 yml 做不到的事——设置生成流程图用的字体。异步执行器开关、
 * 历史级别这类都在 {@code application.yml} 的 {@code flowable.*} 下配，
 * 别在代码里再设一遍，两处打架时排查很痛苦。
 */
@Configuration
@EnableConfigurationProperties(FlowableProperties.class)
public class FlowableConfig implements EngineConfigurationConfigurer<SpringProcessEngineConfiguration> {

    private static final Logger log = LoggerFactory.getLogger(FlowableConfig.class);

    private final FlowableProperties properties;

    public FlowableConfig(FlowableProperties properties) {
        this.properties = properties;
    }

    @Override
    public void configure(SpringProcessEngineConfiguration engineConfiguration) {
        String font = resolveFont(properties.getDiagram().getFontFamily(),
                properties.getDiagram().getFallbackFontFamily());
        engineConfiguration.setActivityFontName(font);
        engineConfiguration.setLabelFontName(font);
        engineConfiguration.setAnnotationFontName(font);
        log.info("流程图字体设置为 {}", font);
    }

    /**
     * 首选字体不存在时必须回退，否则部署到没有中文字体的 Linux 容器里，
     * 生成图片会在画字时失败或画出方框。
     */
    private String resolveFont(String preferred, String fallback) {
        Set<String> available = Set.of(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        if (available.contains(preferred)) {
            return preferred;
        }
        if (available.contains(fallback)) {
            log.warn("字体 {} 不存在，回退到 {}", preferred, fallback);
            return fallback;
        }
        log.warn("字体 {} / {} 都不存在，回退到 SansSerif", preferred, fallback);
        return "SansSerif";
    }
}