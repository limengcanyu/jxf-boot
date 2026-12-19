package org.asura.configuration.processor.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.configuration.processor.config.ProcessorProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 一个只有两行逻辑的控制器——但它是"属性真的绑上了"的最短验证入口。
 */
class IndexControllerTest {

    private final IndexController controller = new IndexController(new ProcessorProperties("rock"));

    @Test
    @DisplayName("/ 返回固定问候语")
    void indexReturnsBanner() {
        assertThat(controller.index()).isEqualTo("welcome here");
    }

    @Test
    @DisplayName("/getProcessorName 返回绑定到的 processor.name")
    void processorNameComesFromProperties() {
        assertThat(controller.getProcessorName()).isEqualTo("rock");
    }
}