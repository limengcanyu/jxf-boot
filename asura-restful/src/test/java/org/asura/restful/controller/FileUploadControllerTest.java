package org.asura.restful.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 上传逻辑的纯单元测试：不启 Spring，直接用 {@link MockMultipartFile} + 临时目录。
 *
 * <p>原实现没有任何断言，异常用 {@code printStackTrace()} 吞掉；这里把"文件名清洗"和"落盘"分开验。
 */
class FileUploadControllerTest {

    @TempDir
    Path tempDir;

    private FileUploadController controller;

    @BeforeEach
    void setUp() {
        controller = new FileUploadController(tempDir.toString());
    }

    @Test
    void stripsDirectoryTraversalFromFilename() {
        assertEquals("passwd", FileUploadController.safeName("../../etc/passwd"));
        assertEquals("evil.txt", FileUploadController.safeName("C:\\Windows\\evil.txt"));
        assertEquals("a.txt", FileUploadController.safeName("a.txt"));
        // 分隔符就在第 0 位（绝对路径）同样要剥掉，否则拿到的是完整绝对路径
        assertEquals("passwd", FileUploadController.safeName("/etc/passwd"));
        assertEquals("boot.ini", FileUploadController.safeName("\\boot.ini"));
    }

    @Test
    void normalizesWeirdFilenames() {
        assertEquals("unnamed", FileUploadController.safeName(null));
        assertEquals("unnamed", FileUploadController.safeName("   "));
        assertEquals("unnamed", FileUploadController.safeName(".."));
        assertEquals("unnamed", FileUploadController.safeName("."));
        // 控制字符会让日志和 HTTP 头出问题，统一替换成下划线
        assertEquals("a_b.txt", FileUploadController.safeName("a\nb.txt"));
    }

    @Test
    void storesFileInsideUploadRoot() throws IOException {
        MockMultipartFile file = new MockMultipartFile("file", "../escape.txt", "text/plain", "hello".getBytes());

        String storedName = controller.store(file);

        Path stored = tempDir.resolve(storedName);
        assertTrue(Files.exists(stored), "文件应落在上传根目录内");
        assertEquals("hello", Files.readString(stored));
        assertFalse(storedName.contains(".."), "存储名不能保留路径成分");
    }

    @Test
    void singleUploadReturnsOkWithStoredName() {
        MockMultipartFile file = new MockMultipartFile("file", "report.txt", "text/plain", "data".getBytes());

        ResponseEntity<String> response = controller.uploadFile(file);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody().contains("report.txt"));
    }

    @Test
    void singleUploadRejectsEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);

        ResponseEntity<String> response = controller.uploadFile(empty);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void multipleUploadReturnsOkWhenAllSucceed() {
        MockMultipartFile a = new MockMultipartFile("files", "a.txt", "text/plain", "a".getBytes());
        MockMultipartFile b = new MockMultipartFile("files", "b.txt", "text/plain", "b".getBytes());

        ResponseEntity<Map<String, Object>> response = controller.uploadMultipleFiles(new MockMultipartFile[]{a, b});

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(2, ((List<?>) response.getBody().get("uploadedFiles")).size());
        assertTrue(((List<?>) response.getBody().get("failedFiles")).isEmpty());
    }

    @Test
    void multipleUploadReportsEmptyFilesAsFailed() {
        MockMultipartFile ok = new MockMultipartFile("files", "a.txt", "text/plain", "a".getBytes());
        MockMultipartFile empty = new MockMultipartFile("files", "b.txt", "text/plain", new byte[0]);

        ResponseEntity<Map<String, Object>> response = controller.uploadMultipleFiles(new MockMultipartFile[]{ok, empty});

        assertEquals(HttpStatus.MULTI_STATUS, response.getStatusCode(), "部分成功应返回 207");
        assertEquals(1, ((List<?>) response.getBody().get("uploadedFiles")).size());
        assertEquals(List.of("b.txt"), response.getBody().get("failedFiles"));
    }

    @Test
    void singleUploadReturns500WhenDiskFails() {
        // 磁盘满/无权限时 transferTo 抛 IOException，接口要回 500 且不泄露路径
        ResponseEntity<String> response = controller.uploadFile(brokenFile("file", "a.txt"));

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("文件上传失败", response.getBody());
    }

    @Test
    void multipleUploadKeepsSuccessfulOnesWhenOneFails() {
        MockMultipartFile ok = new MockMultipartFile("files", "ok.txt", "text/plain", "ok".getBytes());

        ResponseEntity<Map<String, Object>> response = controller.uploadMultipleFiles(
                new MockMultipartFile[]{ok, brokenFile("files", "broken.txt")});

        assertEquals(HttpStatus.MULTI_STATUS, response.getStatusCode());
        assertEquals(1, ((List<?>) response.getBody().get("uploadedFiles")).size(),
                "已成功的文件不能因为另一个失败而被回滚");
        assertEquals(List.of("broken.txt"), response.getBody().get("failedFiles"));
    }

    @Test
    void multipleUploadRejectsEmptyArray() {
        ResponseEntity<Map<String, Object>> response = controller.uploadMultipleFiles(new MockMultipartFile[0]);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void multipleUploadRejectsNullArray() {
        // 参数缺失时 Spring 会先抛 MissingServletRequestParameter；直接调方法时传 null 也不能 NPE
        ResponseEntity<Map<String, Object>> response = controller.uploadMultipleFiles(null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    void resolveTargetRejectsEscapingRoot() {
        // safeName 已经洗过一遍，但落盘前的第二道校验要单独可验：给它一个带目录成分的名字
        assertThrows(IllegalArgumentException.class, () -> controller.resolveTarget("../../etc/passwd"));
        assertEquals("ok.txt", controller.resolveTarget("ok.txt").getFileName().toString());
    }

    /** 模拟落盘失败：transferTo 直接抛 IOException。 */
    private static MockMultipartFile brokenFile(String fieldName, String filename) {
        return new MockMultipartFile(fieldName, filename, "text/plain", "x".getBytes()) {
            @Override
            public void transferTo(Path dest) throws IOException {
                throw new IOException("disk full");
            }
        };
    }
}
