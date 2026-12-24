package org.asura.code.executor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 开关打开时的端到端行为。
 *
 * <p>整改前这两个接口永远是 {@code {"code":200,"data":""}}——提交什么代码都不会被执行。
 * 这里每条断言都在验证"代码真的跑了"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "asura.code-executor.enabled=true",
                "asura.code-executor.timeout=3s"
        })
@DisplayName("执行接口：开启态")
class ExecuteEndpointIT {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP =
            new ParameterizedTypeReference<>() {
            };

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    /** 不点状态码：超时/子进程被杀这类用例关心的是 body 里的 code，HTTP 状态另有专门用例验。 */
    private Map<String, Object> postCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("javaCode", code);
        return client.post().uri("/api/java/execute/code")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .expectBody(MAP).returnResult().getResponseBody();
    }

    private Map<String, Object> postCode(String code, int expectedStatus) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("javaCode", code);
        return client.post().uri("/api/java/execute/code")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(MAP).returnResult().getResponseBody();
    }

    private Map<String, Object> postUpload(ByteArrayResource file, int expectedStatus) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", file);
        return client.post().uri("/api/java/execute/upload")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form)
                .exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(MAP).returnResult().getResponseBody();
    }

    @Test
    @DisplayName("提交源码 → 真的跑起来并拿到 stdout")
    void runCode() {
        Map<String, Object> body = postCode("""
                public class Hello {
                    public static void main(String[] args) {
                        System.out.println("IT-HELLO");
                    }
                }
                """, 200);

        assertThat(body).isNotNull();
        assertThat(body.get("code")).isEqualTo(200);
        Map<?, ?> data = (Map<?, ?>) body.get("data");
        assertThat(data.get("success")).isEqualTo(true);
        assertThat(data.get("output").toString()).contains("IT-HELLO");
    }

    @Test
    @DisplayName("注释里带 class 关键字的源码照常能跑")
    void commentWithClassKeywordStillRuns() {
        Map<String, Object> body = postCode("""
                // class Helper 只是说明
                public class RealOne {
                    public static void main(String[] args) {
                        System.out.println("IT-REAL");
                    }
                }
                """, 200);

        Map<?, ?> data = (Map<?, ?>) body.get("data");
        assertThat(data.get("output").toString()).contains("IT-REAL");
    }

    @Test
    @DisplayName("超时被杀，死之前打印的内容也要回给调用方")
    void timeoutKeepsPartialOutput() {
        Map<String, Object> body = postCode("""
                public class Chatty {
                    public static void main(String[] args) {
                        System.out.println("IT-TICK");
                        System.out.flush();
                        while (true) { }
                    }
                }
                """);

        assertThat(body.get("code")).isEqualTo(400);
        Map<?, ?> data = (Map<?, ?>) body.get("data");
        assertThat(data.get("output").toString())
                .contains("执行超时")
                .contains("IT-TICK");
    }

    @Test
    @DisplayName("语法错误在编译前就被校验挡住")
    void rejectSyntaxError() {
        Map<String, Object> body = postCode("public class Bad { int x = ; }");

        assertThat(body.get("code")).isEqualTo(400);
        assertThat(body.get("msg").toString()).contains("语法错误");
        assertThat(body.get("msg").toString()).doesNotContain("Problem stacktrace");
    }

    @Test
    @DisplayName("System.exit 在进编译器之前被拦")
    void rejectSystemExit() {
        Map<String, Object> body = postCode(
                "public class Evil { public static void main(String[] a) { System.exit(0); } }");

        assertThat(body.get("code")).isEqualTo(400);
        assertThat(body.get("msg").toString()).contains("System.exit");
    }

    @Test
    @DisplayName("进不了编译器也要保住主进程：源码空 / 死循环超时")
    void surviveTimeout() {
        assertThat(postCode("public class Loop { public static void main(String[] a) { while (true) { } } }")
                .get("msg")).isEqualTo("执行失败");

        // 上一条把子进程耗死之后，接口还得能正常响应
        assertThat(postCode("public class Again { public static void main(String[] a) {"
                + " System.out.println(\"AGAIN\"); } }").get("code")).isEqualTo(200);
    }

    @Test
    @DisplayName("空源码返回 400 而不是 500")
    void rejectBlankSource() {
        // 状态码与 body 的 code 必须一致：改造前这里是 HTTP 200 + body code 400
        Map<String, Object> body = postCode("   ", 400);

        assertThat(body.get("code")).isEqualTo(400);
        assertThat(body.get("msg").toString()).contains("不能为空");
    }

    @Test
    @DisplayName("上传 .java 文件同样执行成功")
    void uploadJavaFile() {
        ByteArrayResource file = new ByteArrayResource("""
                public class Up {
                    public static void main(String[] args) {
                        System.out.println("IT-UPLOAD");
                    }
                }
                """.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "Up.java";
            }
        };

        Map<String, Object> body = postUpload(file, 200);

        assertThat(body.get("code")).isEqualTo(200);
        assertThat(((Map<?, ?>) body.get("data")).get("output").toString()).contains("IT-UPLOAD");
    }

    @Test
    @DisplayName("非 .java 文件被拒")
    void rejectNonJavaUpload() {
        ByteArrayResource file = new ByteArrayResource("hello".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return "hello.txt";
            }
        };

        Map<String, Object> body = postUpload(file, 400);

        assertThat(body.get("code")).isEqualTo(400);
        assertThat(body.get("msg").toString()).contains("仅支持 .java");
    }

    // ------------------------------------------------------------------
    // 框架自己抛的错误：状态码、body code、形状必须一致
    // ------------------------------------------------------------------

    /** {@code body} 传 null 表示不带请求体；{@code accept} 传 null 表示不设 Accept。 */
    private EntityExchangeResult<String> raw(HttpMethod method, String path,
                                             MediaType contentType, String body, String accept) {
        RestTestClient.RequestBodySpec spec = client.method(method).uri(path);
        if (contentType != null) {
            spec = spec.contentType(contentType);
        }
        if (accept != null) {
            spec = spec.accept(MediaType.parseMediaType(accept));
        }
        RestTestClient.RequestHeadersSpec<?> ready = body == null ? spec : spec.body(body);
        return ready.exchange().expectBody(String.class).returnResult();
    }

    private static void assertEnvelope(EntityExchangeResult<String> result, int status, String mustContain) {
        assertThat(result.getStatus().value()).isEqualTo(status);
        MediaType contentType = result.getResponseHeaders().getContentType();
        assertThat(contentType).isNotNull();
        assertThat(contentType.isCompatibleWith(MediaType.APPLICATION_JSON))
                .as("错误响应必须是 JSON，实际是 %s", contentType)
                .isTrue();
        assertThat(result.getResponseBody()).contains("\"code\":" + status).contains(mustContain);
        // 这个模块的信封自带 timestamp/requestId，所以不能按"没有 timestamp"判；
        // 判的是"不是 Boot 默认体"——那个只有 timestamp/path/status/error，没有 code/requestId
        assertThat(result.getResponseBody()).contains("\"requestId\"").doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("拿 JSON 打上传接口 → 415，而不是 400 + 框架英文原文")
    void jsonBodyOnUploadIs415() {
        EntityExchangeResult<String> result = raw(HttpMethod.POST, "/api/java/execute/upload",
                MediaType.APPLICATION_JSON, "{}", null);

        assertEnvelope(result, 415, "该接口只接受 multipart/form-data");
        assertThat(result.getResponseBody()).doesNotContain("Current request is not a multipart request");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 JSON 404（改造前是 Whitelabel HTML 页）")
    void unknownPathStaysJson() {
        assertEnvelope(raw(HttpMethod.GET, "/api/java/nope", null, null, "text/html"),
                404, "接口不存在或未开启");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 有 body（改造前是空 body）")
    void wrongMethodKeepsBody() {
        assertEnvelope(raw(HttpMethod.GET, "/api/java/execute/code", null, null, "application/xml"),
                405, "请求方法不支持");
    }

    @Test
    @DisplayName("缺参数 + Accept: application/xml → 400 有 body（改造前是空 body）")
    void missingParameterKeepsBody() {
        assertEnvelope(raw(HttpMethod.POST, "/api/java/execute/code",
                MediaType.APPLICATION_FORM_URLENCODED, "", "application/xml"), 400, "缺少必要参数：javaCode");
    }

    @Test
    @DisplayName("执行成功但 Accept 只收 XML → 406 且 body 有内容")
    void unacceptableAcceptIs406() {
        EntityExchangeResult<String> result = raw(HttpMethod.POST, "/api/java/execute/code",
                MediaType.APPLICATION_FORM_URLENCODED,
                "javaCode=public+class+Ok+%7B+public+static+void+main%28String%5B%5D+a%29+%7B+%7D+%7D",
                "application/xml");

        assertEnvelope(result, 406, "Accept 无法满足");
    }
}
