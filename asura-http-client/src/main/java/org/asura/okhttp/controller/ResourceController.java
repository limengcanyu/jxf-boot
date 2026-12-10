package org.asura.okhttp.controller;

import org.asura.okhttp.service.ResourceService;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 资源读取三种方式的演示端点。
 *
 * <p>三种方式对 jar 包内资源的支持能力不同，这是最容易踩坑的地方：
 * <ul>
 *   <li>{@code /resource/classpath} — {@code ClassPathResource}，jar 内可读；</li>
 *   <li>{@code /resource/loader} — {@code ResourceLoader}，按前缀分发；</li>
 *   <li>{@code /resource/file} — {@code FileSystemResource}，只能读磁盘上的真实文件。</li>
 * </ul>
 */
@RestController
public class ResourceController {

    private final ResourceService resourceService;

    public ResourceController(ResourceService resourceService) {
        this.resourceService = resourceService;
    }

    @GetMapping("/resource/classpath")
    public String fromClassPath(@RequestParam(defaultValue = "client/ds.crt") String location) {
        return resourceService.readFromClassPath(location);
    }

    @GetMapping("/resource/loader")
    public String fromResourceLoader(@RequestParam(defaultValue = "classpath:client/ds.crt") String location) {
        return resourceService.readFromResourceLoader(location);
    }

    /**
     * 相对路径示例：{@code /resource/file?path=pom.xml}，根目录由 {@code asura.resource.root} 决定。
     */
    @GetMapping("/resource/file")
    public String fromFileSystem(@RequestParam String path) {
        return resourceService.readFromFileSystem(path);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public org.springframework.http.ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException e) {
        return org.springframework.http.ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
    }
}
