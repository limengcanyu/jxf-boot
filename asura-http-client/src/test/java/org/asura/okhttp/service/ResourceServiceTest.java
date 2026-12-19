package org.asura.okhttp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ResourceService} 的纯单元测试，不启动 Spring。
 */
class ResourceServiceTest {

    @TempDir
    Path root;

    private ResourceService service;

    @BeforeEach
    void setUp() throws IOException {
        Files.writeString(root.resolve("hello.txt"), "你好，资源", StandardCharsets.UTF_8);
        Files.createDirectories(root.resolve("nested"));
        Files.writeString(root.resolve("nested/inner.txt"), "inner", StandardCharsets.UTF_8);
        service = new ResourceService(new DefaultResourceLoader(), root.toString());
    }

    @Test
    void readsFromClassPath() {
        String pem = service.readFromClassPath("client/ds.crt");
        assertTrue(pem.contains("BEGIN CERTIFICATE"));
    }

    @Test
    void readsFromResourceLoaderWithPrefix() {
        assertEquals("inner", service.readFromResourceLoader("file:" + root.resolve("nested/inner.txt")));
    }

    @Test
    void resourceLoaderFilePrefixCannotEscapeRoot() throws IOException {
        Path outside = Files.createTempFile("outside", ".txt");
        Files.writeString(outside, "机密", StandardCharsets.UTF_8);
        try {
            // /resource/file 的越界牢笼不能从 /resource/loader 一个请求就绕开
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> service.readFromResourceLoader("file:" + outside));
            assertTrue(e.getMessage().contains("路径越界"));
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void resourceLoaderRejectsRemoteSchemes() {
        // http: 前缀 = SSRF：服务端替调用方访问内网地址
        for (String location : new String[]{"http://169.254.169.254/latest/meta-data/",
                "HTTPS://example.com/a.txt", "ftp://example.com/a.txt"}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> service.readFromResourceLoader(location));
            assertTrue(e.getMessage().contains("不支持的资源协议"), location);
        }
    }

    @Test
    void resourceLoaderStillReadsClasspathPrefix() {
        // 白名单不能把正常用法一起拦掉：classpath: 前缀必须照旧可读
        assertTrue(service.readFromResourceLoader("classpath:client/ds.crt").contains("BEGIN CERTIFICATE"));
    }

    @Test
    void resourceLoaderTreatsBareLocationAsClasspath() {
        // 没有前缀时按 classpath 处理，不能当成文件系统绝对路径
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromResourceLoader("/etc/passwd"));
        assertTrue(e.getMessage().contains("资源不存在"));
    }

    @Test
    void readsFromFileSystemRelativeToRoot() {
        assertEquals("你好，资源", service.readFromFileSystem("hello.txt"));
        assertEquals("inner", service.readFromFileSystem("nested/inner.txt"));
    }

    @Test
    void rejectsPathTraversal() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromFileSystem("../../etc/passwd"));
        assertTrue(e.getMessage().contains("路径越界"));
    }

    @Test
    void rejectsMissingResource() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromFileSystem("not-there.txt"));
        assertTrue(e.getMessage().contains("资源不存在"));
    }

    @Test
    void rejectsBlankLocation() {
        assertThrows(IllegalArgumentException.class, () -> service.readFromFileSystem(" "));
        assertThrows(IllegalArgumentException.class, () -> service.readFromResourceLoader(null));
    }

    @Test
    void exposesNormalizedRoot() {
        assertEquals(root.toAbsolutePath().normalize(), service.getResourceRoot());
    }

    @Test
    void wrapsIoFailureAsIllegalState() {
        // exists() 说存在、真正打开却失败：这是"磁盘/权限/句柄"问题，属于服务端故障，不能当 404
        org.springframework.core.io.Resource broken =
                new org.springframework.core.io.AbstractResource() {
                    @Override
                    public boolean exists() {
                        return true;
                    }

                    @Override
                    public java.io.InputStream getInputStream() throws java.io.IOException {
                        throw new java.io.IOException("设备忙");
                    }

                    @Override
                    public String getDescription() {
                        return "broken";
                    }
                };
        org.springframework.core.io.ResourceLoader loader =
                new org.springframework.core.io.DefaultResourceLoader() {
                    @Override
                    public org.springframework.core.io.Resource getResource(String location) {
                        return broken;
                    }
                };
        ResourceService brokenService = new ResourceService(loader, root.toString());

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> brokenService.readFromResourceLoader("classpath:whatever"));

        assertTrue(e.getMessage().contains("读取资源失败"));
        assertTrue(e.getCause() instanceof java.io.IOException);
    }

    @Test
    void rejectsBlankAndNullLocationOnBothEntries() {
        // 两个入口的判空分支要各自覆盖：原来只测了其中一半
        assertThrows(IllegalArgumentException.class, () -> service.readFromResourceLoader(" "));
        assertThrows(IllegalArgumentException.class, () -> service.readFromResourceLoader(null));
        assertThrows(IllegalArgumentException.class, () -> service.readFromFileSystem(""));
        assertThrows(IllegalArgumentException.class, () -> service.readFromFileSystem(null));
    }

    @Test
    void rejectsOversizeResourceInsteadOfTruncating() throws IOException {
        // 1 MiB + 1 字节：超限必须报错。截断的话调用方会拿到 1 MiB "看似完整"的内容，
        // HTTP 200、无告警，导出的文件缺尾巴也看不出来
        byte[] oversize = new byte[1024 * 1024 + 1];
        Arrays.fill(oversize, (byte) 'a');
        Files.write(root.resolve("big.txt"), oversize);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromFileSystem("big.txt"));
        assertTrue(e.getMessage().contains("上限"), "错误信息里要说清是超了上限：" + e.getMessage());
    }

    @Test
    void allowsResourceExactlyAtLimit() throws IOException {
        // 边界是 1024*1024，正好等于上限必须能读，不能差一个字节就拒
        byte[] exact = new byte[1024 * 1024];
        Arrays.fill(exact, (byte) 'a');
        Files.write(root.resolve("exact.txt"), exact);

        assertEquals(1024 * 1024, service.readFromFileSystem("exact.txt").length());
    }

    @Test
    void rejectsSymlinkPointingOutsideRoot(@TempDir Path outside) throws IOException {
        // root/link -> root 之外的文件：字面路径确实在 root 之下，只有按真实路径才拦得住
        Path secret = outside.resolve("secret.txt");
        Files.writeString(secret, "不该被读到", StandardCharsets.UTF_8);
        Files.createSymbolicLink(root.resolve("link.txt"), secret);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromFileSystem("link.txt"));
        assertTrue(e.getMessage().contains("符号链接"), "要说明是符号链接越界：" + e.getMessage());
    }

    @Test
    void allowsSymlinkPointingInsideRoot() throws IOException {
        // 指向根目录之内是正常用法（部署脚本常用软链接切版本），不能一起禁掉
        Files.createSymbolicLink(root.resolve("alias.txt"), root.resolve("hello.txt"));

        assertEquals("你好，资源", service.readFromFileSystem("alias.txt"));
    }

    @Test
    void rejectsSelfLoopSymlink() throws IOException {
        // 指向自己的符号链接：跟随式 exists() 会返回 false（JDK 吞掉 ELOOP），
        // 只做字面路径检查会被静默放过，之后 read() 报"资源不存在"，把问题说成"文件没有"。
        Files.createSymbolicLink(root.resolve("loop.txt"), root.resolve("loop.txt"));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromFileSystem("loop.txt"));
        assertTrue(e.getMessage().contains("无法解析真实路径"), "要说清是路径本身坏了：" + e.getMessage());
    }

    @Test
    void rejectsDanglingSymlink() throws IOException {
        // 失效链接：目标不存在，但链接条目本身存在，同样是坏入参
        Files.createSymbolicLink(root.resolve("dangling.txt"), root.resolve("gone.txt"));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.readFromFileSystem("dangling.txt"));
        assertTrue(e.getMessage().contains("无法解析真实路径"), e.getMessage());
    }
}
