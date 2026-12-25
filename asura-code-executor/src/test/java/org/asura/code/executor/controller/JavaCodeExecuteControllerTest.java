package org.asura.code.executor.controller;

import org.asura.code.executor.config.CodeExecutorProperties;
import org.asura.code.executor.core.JavaCodeValidator;
import org.asura.code.executor.core.JavaSourceRunner;
import org.asura.code.executor.dto.ExecuteResult;
import org.asura.code.executor.dto.ResultDTO;
import org.asura.code.executor.util.ClassNameResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 控制器只做"形状判断 + 转调"，但每条早退分支都是一次明确的接口契约。
 *
 * <p>三条边界值得单独看：源码大小按 UTF-8 **字节数**比（中文源码容易超），
 * 类名缺省时要从源码里解析出来（否则 javac 会报"类名与文件名不匹配"），
 * 校验不通过必须在启动子进程之前返回（否则等于白付一次编解码成本）。
 */
@DisplayName("JavaCodeExecuteController：入参校验与转调")
class JavaCodeExecuteControllerTest {

    private static final String HELLO = """
            public class Hello {
                public static void main(String[] args) {
                    System.out.println("HI");
                }
            }
            """;

    private final JavaSourceRunner runner = mock(JavaSourceRunner.class);
    private final JavaCodeValidator validator = new JavaCodeValidator();
    private final ClassNameResolver resolver = new ClassNameResolver();

    private JavaCodeExecuteController controller(int maxSourceBytes) {
        return new JavaCodeExecuteController(runner, validator, resolver,
                new CodeExecutorProperties(true, Duration.ofSeconds(5), Duration.ofSeconds(10), 16384, maxSourceBytes));
    }

    @Test
    @DisplayName("文本提交成功：类名从源码解析，结果原样返回")
    void runsSourceAndResolvesClassName() {
        when(runner.run("Hello", HELLO)).thenReturn(ExecuteResult.ok("HI\n", 12));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByCode(HELLO, null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().code()).isEqualTo(200);
        assertThat(response.getBody().data().success()).isTrue();
        assertThat(response.getBody().data().output()).isEqualTo("HI\n");
        verify(runner).run("Hello", HELLO);
    }

    @Test
    @DisplayName("注释里先出现 class 时，仍按真实类型建文件")
    void commentDoesNotDerailClassName() {
        String source = """
                // class Helper 是辅助类
                public class Real {
                    public static void main(String[] args) { }
                }
                """;
        when(runner.run("Real", source)).thenReturn(ExecuteResult.ok("", 5));

        controller(65536).runByCode(source, null);

        verify(runner).run("Real", source);
    }

    @Test
    @DisplayName("显式给了类名就用调用方的，不再从源码里猜")
    void explicitClassNameWins() {
        when(runner.run("Given", HELLO)).thenReturn(ExecuteResult.ok("HI\n", 12));

        controller(65536).runByCode(HELLO, "Given");

        verify(runner).run("Given", HELLO);
    }

    @Test
    @DisplayName("空白源码不启动子进程")
    void blankSourceIsRejected() {
        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByCode("   ", null);

        // 状态码必须跟 body 的 code 一致：整改前这里是 HTTP 200 + body code 400
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("不能为空");
        verify(runner, never()).run(anyString(), anyString());
    }

    @Test
    @DisplayName("源码大小按 UTF-8 字节数算：中文提交更容易超限")
    void sourceSizeIsCountedInUtf8Bytes() {
        // 40 个汉字 = 120 字节，字符数只有 40，按字符比会放过它
        String chinese = "中".repeat(40);

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(60).runByCode(chinese, "X");

        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("源码超过 60 字节");
        verify(runner, never()).run(anyString(), anyString());
    }

    @Test
    @DisplayName("校验不通过时把每条违规都带回去，且不进子进程")
    void validatorProblemsBlockExecution() {
        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByCode(
                "public class Evil { public static void main(String[] a) { System.exit(0); } }", null);

        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("源码未通过校验").contains("System.exit");
        verify(runner, never()).run(anyString(), anyString());
    }

    @Test
    @DisplayName("编译失败给 400 + 编译失败文案，但 data 里仍带明细")
    void compileFailureKeepsDetail() {
        when(runner.run(anyString(), anyString()))
                .thenReturn(ExecuteResult.compileFailed("Hello.java:2: 错误", 8));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByCode(HELLO, null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).isEqualTo("编译失败");
        assertThat(response.getBody().data().compileError()).contains("Hello.java");
    }

    @Test
    @DisplayName("运行失败（超时/非零退出）与编译失败区分开")
    void runtimeFailureIsNotCompileFailure() {
        when(runner.run(anyString(), anyString()))
                .thenReturn(ExecuteResult.failed("执行超时（1 秒）", 1000));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByCode(HELLO, null);

        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).isEqualTo("执行失败");
        assertThat(response.getBody().data().output()).contains("执行超时");
    }

    @Test
    @DisplayName("上传空文件直接拒")
    void emptyUploadRejected() {
        MultipartFile file = new MockMultipartFile("file", "A.java", null, new byte[0]);

        assertThat(controller(65536).runByFile(file).getStatusCode().value()).isEqualTo(400);
        assertThat(controller(65536).runByFile(file).getBody().code()).isEqualTo(400);
    }

    @Test
    @DisplayName("文件名为空被拒：拿不到类名就无法建源文件")
    void missingFilenameRejected() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn(null);

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByFile(file);

        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("仅支持 .java");
    }

    @Test
    @DisplayName("非 .java 后缀被拒")
    void nonJavaUploadRejected() {
        MultipartFile file = new MockMultipartFile("file", "A.txt", null, "hi".getBytes(StandardCharsets.UTF_8));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByFile(file);

        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("仅支持 .java");
    }

    @Test
    @DisplayName("上传文件超过源码上限被拒")
    void oversizedUploadRejected() {
        MultipartFile file = new MockMultipartFile("file", "A.java", null, HELLO.getBytes(StandardCharsets.UTF_8));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(20).runByFile(file);

        assertThat(response.getBody().code()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("源码超过 20 字节");
    }

    @Test
    @DisplayName("上传文件正好等于上限时不拒：上限是「不超过」，不是「小于」")
    void uploadExactlyAtLimitIsAccepted() {
        byte[] bytes = HELLO.getBytes(StandardCharsets.UTF_8);
        MultipartFile file = new MockMultipartFile("file", "Hello.java", null, bytes);
        when(runner.run("Hello", HELLO)).thenReturn(ExecuteResult.ok("HI\n", 5));

        // size == maxSourceBytes：`size > max` 改成 `>=` 就会把这一份合法文件误拒，
        // 而"超限被拒"那条用例（20 字节上限）两个方向都是 400，抓不到边界
        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(bytes.length).runByFile(file);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().code()).isEqualTo(200);
        assertThat(response.getBody().data().output()).isEqualTo("HI\n");
    }

    @Test
    @DisplayName("文本提交正好等于上限时不拒（同上，边界在 UTF-8 字节数上）")
    void sourceExactlyAtByteLimitIsAccepted() {
        int limit = HELLO.getBytes(StandardCharsets.UTF_8).length;
        when(runner.run("Hello", HELLO)).thenReturn(ExecuteResult.ok("HI\n", 5));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(limit).runByCode(HELLO, null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
    }

    @Test
    @DisplayName("读文件流失败给 400，不是 500")
    void uploadStreamFailureIsBadRequest() throws IOException {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("A.java");
        when(file.getSize()).thenReturn(10L);
        when(file.getInputStream()).thenThrow(new IOException("磁盘不可读"));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByFile(file);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().msg())
                .contains("读取上传文件失败")
                // 磁盘/路径这类内部细节只进日志，不回给调用方
                .doesNotContain("磁盘不可读");
    }

    @Test
    @DisplayName("上传 .java 正常执行，类名取自文件名")
    void uploadRunsWithFilenameAsClassName() {
        MultipartFile file = new MockMultipartFile("file", "FromFile.java", null, HELLO.getBytes(StandardCharsets.UTF_8));
        when(runner.run("FromFile", HELLO)).thenReturn(ExecuteResult.ok("HI\n", 9));

        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByFile(file);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().code()).isEqualTo(200);
        assertThat(response.getBody().data().output()).isEqualTo("HI\n");
    }

    @Test
    @DisplayName("源码是 null（不是空白）也走同一个 400，不能落进 NPE")
    void nullSourceIsRejected() {
        ResponseEntity<ResultDTO<ExecuteResult>> response = controller(65536).runByCode(null, null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().msg()).contains("不能为空");
        verify(runner, never()).run(anyString(), anyString());
    }

    @Test
    @DisplayName("类名传空白串等同于没传，仍从源码解析")
    void blankClassNameFallsBackToResolver() {
        when(runner.run("Hello", HELLO)).thenReturn(ExecuteResult.ok("HI\n", 5));

        controller(65536).runByCode(HELLO, "   ");

        verify(runner).run("Hello", HELLO);
    }

    @Test
    @DisplayName("认不出来的业务码按 500 出去，不能悄悄回 200")
    void unknownBusinessCodeBecomes500() {
        ResponseEntity<ResultDTO<ExecuteResult>> response =
                JavaCodeExecuteController.respond(ResultDTO.of(999, "自定义码", null));

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().code()).isEqualTo(999);
        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("application/json");
    }
}
