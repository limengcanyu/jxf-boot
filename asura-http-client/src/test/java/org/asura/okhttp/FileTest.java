package org.asura.okhttp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spring {@code Resource} 五种读法的对照测试：classpath / 文件系统 / 输入流 / 资源加载器。
 *
 * <p>原先这里带 {@code @SpringBootTest}，其中两条把证书路径硬编码成作者本机的
 * {@code D:/IdeaProjects-MyProject/...}，换机器必然 FileNotFound。现在改成纯单元测试，
 * 外部文件用 JUnit 的 {@code @TempDir} 现场生成，不再依赖任何绝对路径，也不再启动 Spring。
 */
class FileTest {

    private static final String CERT = "client/ds.crt";

    @Test
    void classPathResource() throws IOException {
        ClassPathResource resource = new ClassPathResource(CERT);
        assertCertificate(resource);
    }

    @Test
    void fileSystemResource(@TempDir Path tempDir) throws IOException {
        Path certFile = writeTempCert(tempDir);
        FileSystemResource resource = new FileSystemResource(certFile);
        assertCertificate(resource);
    }

    @Test
    void inputStreamResource(@TempDir Path tempDir) throws IOException {
        Path certFile = writeTempCert(tempDir);
        try (InputStream in = new FileInputStream(certFile.toFile())) {
            assertCertificate(new InputStreamResource(in));
        }
    }

    @Test
    void resourceLoader() throws IOException {
        Resource resource = new DefaultResourceLoader().getResource("classpath:" + CERT);
        assertCertificate(resource);
    }

    @Test
    void fileSystemResourceKnowsFilePath(@TempDir Path tempDir) throws IOException {
        Path certFile = writeTempCert(tempDir);
        FileSystemResource resource = new FileSystemResource(certFile);
        assertTrue(resource.exists());
        assertTrue(resource.isFile());
        assertTrue(resource.getPath().endsWith("ds.crt"));
    }

    private Path writeTempCert(Path tempDir) throws IOException {
        // 内容与 classpath:client/ds.crt 一致，保证两条分支读的是同一份素材
        String pem = new String(new ClassPathResource(CERT).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        Path certFile = tempDir.resolve("ds.crt");
        Files.writeString(certFile, pem, StandardCharsets.UTF_8);
        return certFile;
    }

    private void assertCertificate(Resource resource) throws IOException {
        assertTrue(resource.exists(), "证书文件必须存在");
        String content = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertFalse(content.isBlank(), "证书内容不能为空");
        assertTrue(content.contains("BEGIN CERTIFICATE"), "应当是 PEM 格式证书");
    }
}
