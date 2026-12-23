package org.asura.admin.server;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 监控端的访问控制。
 *
 * <p>Spring Boot Admin 默认不带任何鉴权，而它会把被监控应用的 actuator 全部转发出去，
 * 等于把整片机器的内部状态挂到公网。这里锁住四件事：匿名进不去、密码错了进不去、
 * 密码对了拿到的是空实例列表、匿名看不到控制台首页。
 *
 * <p>每条请求都显式带 {@code Accept: application/json}。不带的时候匿名访问会被
 * {@code formLogin} 重定向到登录页，测试客户端跟着重定向走一圈拿到 200，
 * 看起来"匿名也能访问"——这正是最初把这条断言写错的原因。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@ActiveProfiles("server")
class AdminServerSecurityIT {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate anonymous;

    private ResponseEntity<String> getAsJson(TestRestTemplate template, String path) {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
        return template.exchange("http://localhost:" + port + path, HttpMethod.GET,
                new HttpEntity<>(headers), String.class);
    }

    @Test
    @DisplayName("匿名读 /instances 返回 401")
    void anonymousCannotReadInstances() {
        assertThat(getAsJson(anonymous, "/instances").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("匿名打开控制台首页只会得到登录页，不会拿到 SPA")
    void anonymousDoesNotSeeTheConsole() {
        ResponseEntity<String> response = anonymous.getForEntity("http://localhost:" + port + "/", String.class);
        String body = response.getBody() == null ? "" : response.getBody();
        // 匿名时要么被重定向到登录页，要么直接 401；无论如何不该出现控制台自己的标题
        assertThat(body).doesNotContain("<title>Spring Boot Admin</title>");
    }

    @Test
    @DisplayName("密码错误返回 401")
    void wrongPasswordIsRejected() {
        TestRestTemplate wrong = new TestRestTemplate("admin", "not-the-password");
        assertThat(getAsJson(wrong, "/instances").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("注册指向内网或云元数据的实例被 SSRF 防护拦下")
    void registeringInternalAddressIsBlocked() {
        TestRestTemplate admin = new TestRestTemplate("admin", "asura");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_JSON));
        String body = "{\"name\":\"evil\",\"healthUrl\":\"http://10.0.0.1/actuator/health\","
                + "\"serviceUrl\":\"http://10.0.0.1/\"}";

        ResponseEntity<String> response = admin.exchange("http://localhost:" + port + "/instances",
                HttpMethod.POST, new HttpEntity<>(body, headers), String.class);

        // SsrfProtectionException 没被 SBA 映射成 4xx，直接抛成 500；只要不是 2xx 就说明拦住了
        assertThat(response.getStatusCode().is5xxServerError()).isTrue();
        // 被拦下的实例不会进列表
        assertThat(getAsJson(admin, "/instances").getBody()).isEqualTo("[]");
    }

    @Test
    @DisplayName("带凭据能读到 /instances，尚未注册任何实例时是空数组")
    void authenticatedReadsEmptyInstanceList() {
        TestRestTemplate admin = new TestRestTemplate("admin", "asura");
        ResponseEntity<String> response = getAsJson(admin, "/instances");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("[]");
    }

}