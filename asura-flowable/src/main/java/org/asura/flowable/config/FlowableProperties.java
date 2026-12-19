package org.asura.flowable.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Flowable 示例模块的可配置项。
 */
@ConfigurationProperties("asura.flowable")
public class FlowableProperties {

    private final Diagram diagram = new Diagram();

    public Diagram getDiagram() {
        return diagram;
    }

    public static class Diagram {

        /** 生成流程图时使用的字体，需要支持中文。 */
        private String fontFamily = "宋体";

        /** 首选字体不存在时的回退字体。 */
        private String fallbackFontFamily = "SansSerif";

        /** 生成图片的缩放比例。 */
        private double scaleFactor = 1.0;

        public String getFontFamily() {
            return fontFamily;
        }

        public void setFontFamily(String fontFamily) {
            this.fontFamily = fontFamily;
        }

        public String getFallbackFontFamily() {
            return fallbackFontFamily;
        }

        public void setFallbackFontFamily(String fallbackFontFamily) {
            this.fallbackFontFamily = fallbackFontFamily;
        }

        public double getScaleFactor() {
            return scaleFactor;
        }

        public void setScaleFactor(double scaleFactor) {
            this.scaleFactor = scaleFactor;
        }
    }
}