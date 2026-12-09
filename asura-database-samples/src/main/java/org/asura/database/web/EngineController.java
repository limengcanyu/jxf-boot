package org.asura.database.web;

import java.util.List;

import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前生效的数据访问实现：切 profile 后先打这个接口确认换过去了。
 */
@RestController
@RequestMapping("/api/engine")
public class EngineController {

    private final Environment environment;

    public EngineController(Environment environment) {
        this.environment = environment;
    }

    @GetMapping
    public EngineInfo current() {
        List<String> profiles = List.of(environment.getActiveProfiles());
        return new EngineInfo(profiles.isEmpty() ? "default" : profiles.getFirst(), profiles);
    }

    public record EngineInfo(String engine, List<String> profiles) {
    }
}
