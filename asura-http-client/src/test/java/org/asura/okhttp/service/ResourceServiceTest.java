package org.asura.okhttp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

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
}
