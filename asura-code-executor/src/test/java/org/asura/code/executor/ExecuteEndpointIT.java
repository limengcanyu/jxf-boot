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

        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("仅支持 .java");
    }
}