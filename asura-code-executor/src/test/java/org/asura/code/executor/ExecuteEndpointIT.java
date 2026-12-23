package org.asura.code.executor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
@AutoConfigureTestRestTemplate
@DisplayName("执行接口：开启态")
class ExecuteEndpointIT {

    @Autowired
    private TestRestTemplate rest;

    private ResponseEntity<Map> postCode(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("javaCode", code);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        return rest.postForEntity("/api/java/execute/code", new HttpEntity<>(form, headers), Map.class);
    }

    @Test
    @DisplayName("提交源码 → 真的跑起来并拿到 stdout")
    void runCode() {
        ResponseEntity<Map> response = postCode("""
                public class Hello {
                    public static void main(String[] args) {
                        System.out.println("IT-HELLO");
                    }
                }
                """);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        Map body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.get("code")).isEqualTo(200);
        Map data = (Map) body.get("data");
        assertThat(data.get("success")).isEqualTo(true);
        assertThat(data.get("output").toString()).contains("IT-HELLO");
    }

    @Test
    @DisplayName("注释里带 class 关键字的源码照常能跑")
    void commentWithClassKeywordStillRuns() {
        ResponseEntity<Map> response = postCode("""
                // class Helper 只是说明
                public class RealOne {
                    public static void main(String[] args) {
                        System.out.println("IT-REAL");
                    }
                }
                """);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        Map data = (Map) response.getBody().get("data");
        assertThat(data.get("output").toString()).contains("IT-REAL");
    }

    @Test
    @DisplayName("超时被杀，死之前打印的内容也要回给调用方")
    void timeoutKeepsPartialOutput() {
        ResponseEntity<Map> response = postCode("""
                public class Chatty {
                    public static void main(String[] args) {
                        System.out.println("IT-TICK");
                        System.out.flush();
                        while (true) { }
                    }
                }
                """);

        assertThat(response.getBody().get("code")).isEqualTo(400);
        Map data = (Map) response.getBody().get("data");
        assertThat(data.get("output").toString())
                .contains("执行超时")
                .contains("IT-TICK");
    }

    @Test
    @DisplayName("语法错误在编译前就被校验挡住")
    void rejectSyntaxError() {
        ResponseEntity<Map> response = postCode("public class Bad { int x = ; }");

        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("语法错误");
        assertThat(response.getBody().get("msg").toString()).doesNotContain("Problem stacktrace");
    }

    @Test
    @DisplayName("System.exit 在进编译器之前被拦")
    void rejectSystemExit() {
        ResponseEntity<Map> response = postCode(
                "public class Evil { public static void main(String[] a) { System.exit(0); } }");

        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("System.exit");
    }

    @Test
    @DisplayName("进不了编译器也要保住主进程：源码空 / 死循环超时")
    void surviveTimeout() {
        assertThat(postCode("public class Loop { public static void main(String[] a) { while (true) { } } }")
                .getBody().get("msg")).isEqualTo("执行失败");

        // 上一条把子进程耗死之后，接口还得能正常响应
        assertThat(postCode("public class Again { public static void main(String[] a) {"
                + " System.out.println(\"AGAIN\"); } }").getBody().get("code")).isEqualTo(200);
    }

    @Test
    @DisplayName("空源码返回 400 而不是 500")
    void rejectBlankSource() {
        ResponseEntity<Map> response = postCode("   ");
        // 状态码与 body 的 code 必须一致：改造前这里是 HTTP 200 + body code 400
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("不能为空");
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

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", file);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<Map> response = rest.postForEntity(
                "/api/java/execute/upload", new HttpEntity<>(body, headers), Map.class);

        assertThat(response.getBody().get("code")).isEqualTo(200);
        assertThat(((Map) response.getBody().get("data")).get("output").toString()).contains("IT-UPLOAD");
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

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", file);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<Map> response = rest.postForEntity(
                "/api/java/execute/upload", new HttpEntity<>(body, headers), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("仅支持 .java");
    }

    // ------------------------------------------------------------------
    // 框架自己抛的错误：状态码、body code、形状必须一致
    // ------------------------------------------------------------------

    private ResponseEntity<String> raw(HttpMethod method, String path, HttpEntity<?> entity, String accept) {
        HttpHeaders headers = new HttpHeaders();
        if (entity != null && entity.getHeaders().getContentType() != null) {
            headers.setContentType(entity.getHeaders().getContentType());
        }
        if (accept != null) {
            headers.set(HttpHeaders.ACCEPT, accept);
        }
        return rest.exchange(path, method,
                entity == null ? new HttpEntity<>(headers) : new HttpEntity<>(entity.getBody(), headers),
                String.class);
    }

    private static void assertEnvelope(ResponseEntity<String> response, int status, String mustContain) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isNotNull();
        assertThat(response.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON))
                .as("错误响应必须是 JSON，实际是 %s", response.getHeaders().getContentType())
                .isTrue();
        assertThat(response.getBody()).contains("\"code\":" + status).contains(mustContain);
        // 这个模块的信封自带 timestamp/requestId，所以不能按"没有 timestamp"判；
        // 判的是"不是 Boot 默认体"——那个只有 timestamp/path/status/error，没有 code/requestId
        assertThat(response.getBody()).contains("\"requestId\"").doesNotContain("Whitelabel");
    }

    @Test
    @DisplayName("拿 JSON 打上传接口 → 415，而不是 400 + 框架英文原文")
    void jsonBodyOnUploadIs415() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response = raw(HttpMethod.POST, "/api/java/execute/upload",
                new HttpEntity<>("{}", headers), null);

        assertEnvelope(response, 415, "该接口只接受 multipart/form-data");
        assertThat(response.getBody()).doesNotContain("Current request is not a multipart request");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 JSON 404（改造前是 Whitelabel HTML 页）")
    void unknownPathStaysJson() {
        assertEnvelope(raw(HttpMethod.GET, "/api/java/nope", null, "text/html"),
                404, "接口不存在或未开启");
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 有 body（改造前是空 body）")
    void wrongMethodKeepsBody() {
        assertEnvelope(raw(HttpMethod.GET, "/api/java/execute/code", null, "application/xml"),
                405, "请求方法不支持");
    }

    @Test
    @DisplayName("缺参数 + Accept: application/xml → 400 有 body（改造前是空 body）")
    void missingParameterKeepsBody() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        assertEnvelope(raw(HttpMethod.POST, "/api/java/execute/code",
                new HttpEntity<>("", headers), "application/xml"), 400, "缺少必要参数：javaCode");
    }

    @Test
    @DisplayName("执行成功但 Accept 只收 XML → 406 且 body 有内容")
    void unacceptableAcceptIs406() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        ResponseEntity<String> response = raw(HttpMethod.POST, "/api/java/execute/code",
                new HttpEntity<>("javaCode=public+class+Ok+%7B+public+static+void+main%28String%5B%5D+a%29+%7B+%7D+%7D",
                        headers), "application/xml");

        assertEnvelope(response, 406, "Accept 无法满足");
    }
}
