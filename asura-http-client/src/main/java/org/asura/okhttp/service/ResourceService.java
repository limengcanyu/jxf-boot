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
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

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
     * 用 {@link ResourceLoader} 读取，只放行 {@code classpath:} 与 {@code file:}。
     *
     * <p>为什么不能直接把 location 交给 {@link ResourceLoader}（它对任意前缀都认）：
     * <ul>
     *   <li>{@code file:/etc/passwd} 会绕过本类的根目录限制——{@code /resource/file} 花了大力气建的
     *       越界牢笼，从这个端点一个请求就绕开了；</li>
     *   <li>{@code http://169.254.169.254/...} 则是标准的 SSRF：服务端替调用方去访问内网地址，
     *       把云上元数据、内网管理口暴露成"读资源"。</li>
     * </ul>
     * 所以这里做协议白名单：{@code file:} 和裸路径走同一套越界检查，其它前缀直接 400。
     *
     * @param location 带前缀的资源定位串，或相对 classpath 的裸路径
     */
    public String readFromResourceLoader(String location) {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("location 不能为空");
        }
        int colon = location.indexOf(':');
        String scheme = colon < 0 ? "" : location.substring(0, colon).toLowerCase(Locale.ROOT);
        if (scheme.isEmpty() || "classpath".equals(scheme)) {
            return read(resourceLoader.getResource(location), location);
        }
        if ("file".equals(scheme)) {
            // 剥掉 file: 之后复用同一套根目录检查，符号链接检查也一并复用
            return read(new FileSystemResource(resolveWithinRoot(location.substring(colon + 1), "location")), location);
        }
        throw new IllegalArgumentException(
                "不支持的资源协议：" + scheme + "（只允许 classpath: 与 file:，file: 限定在 " + resourceRoot + " 之下）");
    }

    /**
     * 用 {@link FileSystemResource} 读取，只允许访问 {@code asura.resource.root} 之下的文件。
     *
     * <p>越界检查分两步：先按 {@code normalize()} 后的字面路径挡掉 {@code ../}，
     * 再按 {@code toRealPath()} 的真实路径挡掉符号链接——{@code root/link -> /etc/passwd}
     * 的字面路径确实在 root 之下，只做第一步会原样把 root 之外的文件读出来。</p>
     *
     * @param relativePath 相对于允许根目录的路径
     */
    public String readFromFileSystem(String relativePath) {
        return read(new FileSystemResource(resolveWithinRoot(relativePath, "path")), relativePath);
    }

    /**
     * 把入参解析成根目录之下的真实路径，越界（字面或符号链接）直接拒绝。
     *
     * @param path  相对路径，也接受落在根内的绝对路径
     * @param label 入参在错误信息里的名字
     */
    private Path resolveWithinRoot(String path, String label) {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException(label + " 不能为空");
        }
        Path target = resourceRoot.resolve(path).normalize();
        if (!target.startsWith(resourceRoot)) {
            throw new IllegalArgumentException("路径越界，只允许读取 " + resourceRoot + " 之下的文件");
        }
        rejectSymlinkEscape(target);
        return target;
    }

    /**
     * 目标存在时按真实路径再查一遍，堵住符号链接跳到根目录之外。
     *
     * <p>用 {@code NOFOLLOW_LINKS} 判断存在性：失效或成环的符号链接，跟随检查会返回 {@code false}
     * （JDK 把 ELOOP/ENOENT 一起吞了），等于静默跳过检查。这类路径解析必然失败，
     * 按"入参有问题"返回 400 比 500 更合适——是调用方给了个坏路径，不是服务端故障。</p>
     */
    private void rejectSymlinkEscape(Path target) {
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Path realTarget;
        Path realRoot;
        try {
            realTarget = target.toRealPath();
            realRoot = resourceRoot.toRealPath();
        } catch (IOException e) {
            throw new IllegalArgumentException("无法解析真实路径（可能是失效或成环的符号链接）：" + target, e);
        }
        if (!realTarget.startsWith(realRoot)) {
            throw new IllegalArgumentException(
                    "路径越界（符号链接指向 " + realTarget + "），只允许读取 " + resourceRoot + " 之下的文件");
        }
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
            // 多读 1 个字节用来判断是否超限。原来直接 readNBytes(MAX_BYTES)，超限的文件会被**静默截断**：
            // 调用方拿到 1 MiB 内容、HTTP 200、没有任何提示，看起来就是"文件就这么长"。
            byte[] bytes = in.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                throw new IllegalArgumentException("资源超过 " + MAX_BYTES + " 字节上限：" + location);
            }
            log.debug("读取资源 {}，{} 字节", location, bytes.length);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取资源失败：" + location, e);
        }
    }
}
