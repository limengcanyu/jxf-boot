package org.asura.configuration.processor.controller;

import org.asura.configuration.processor.config.ProcessorProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 读一个被绑定的属性，用于目视验证 {@code processor.name} 生效。
 */
@RestController
public class IndexController {

    private final ProcessorProperties properties;

    public IndexController(ProcessorProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/")
    public String index() {
        return "welcome here";
    }

    /**
     * @return {@code processor.name} 的当前值
     */
    @GetMapping("/getProcessorName")
    public String getProcessorName() {
        return properties.name();
    }

}