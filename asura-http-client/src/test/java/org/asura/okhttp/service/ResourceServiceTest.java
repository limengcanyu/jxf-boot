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
}
