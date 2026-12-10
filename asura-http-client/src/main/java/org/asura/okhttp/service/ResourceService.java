package org.asura.okhttp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 资源读取的三种方式对照：classpath、ResourceLoader、文件系统。
 *
 * <p>原实现是 {@code ResourceService} 接口 + {@code ResourceServiceImpl} 实现，三个方法里有两个把
 * 作者本机路径写死成 {@code D:/IdeaProjects-MyProject/...}，换机器必然 FileNotFound；
 * 异常处理只有 {@code e.printStackTrace()} 然后返回字符串 "null"。现在按本仓库架构规则去掉无意义的接口，
 * 路径全部参数化，文件系统读取限定在 {@code asura.resource.root} 之下以阻断路径穿越，
 * 失败直接抛异常由上层转成 4xx/5xx。
 */
@Service
public class ResourceService {

    private static final Logger log = LoggerFactory.getLogger(ResourceService.class);

    private static final int MAX_BYTES = 1024 * 1024;

    private final ResourceLoader resourceLoader;

    /** 文件系统读取的允许根目录，默认工作目录。 */
    private final Path resourceRoot;

    public ResourceService(ResourceLoader resourceLoader,
                           @Value("${asura.resource.root:.}") String resourceRoot) {
        this.resourceLoader = resourceLoader;
        this.resourceRoot = Paths.get(resourceRoot).toAbsolutePath().normalize();
    }

    /**
     * 用 {@link ClassPathResource} 读取，打进 jar 之后也能读到。
     *
     * @param location classpath 相对路径，例如 {@code client/ds.crt}
     */
    public String readFromClassPath(String location) {
        return read(new ClassPathResource(location), location);
    }

    /**
     * 用 {@link ResourceLoader} 读取，支持 {@code classpath:}、{@code file:}、{@code http:} 等前缀。
     *
     * @param location 带前缀的资源定位串
     */
    public String readFromResourceLoader(String location) {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("location 不能为空");
        }
        return read(resourceLoader.getResource(location), location);
    }

    /**
     * 用 {@link FileSystemResource} 读取，只允许访问 {@code asura.resource.root} 之下的文件。
     *
     * @param relativePath 相对于允许根目录的路径
     */
    public String readFromFileSystem(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IllegalArgumentException("path 不能为空");
        }
        Path target = resourceRoot.resolve(relativePath).normalize();
        if (!target.startsWith(resourceRoot)) {
            throw new IllegalArgumentException("路径越界，只允许读取 " + resourceRoot + " 之下的文件");
        }
        return read(new FileSystemResource(target), relativePath);
    }

    /** 允许根目录，供 controller 在错误信息里回显。 */
    public Path getResourceRoot() {
        return resourceRoot;
    }

    private String read(Resource resource, String location) {
        if (!resource.exists()) {
            throw new IllegalArgumentException("资源不存在：" + location);
        }
        try (InputStream in = resource.getInputStream()) {
            byte[] bytes = in.readNBytes(MAX_BYTES);
            log.debug("读取资源 {}，{} 字节", location, bytes.length);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取资源失败：" + location, e);
        }
    }
}
