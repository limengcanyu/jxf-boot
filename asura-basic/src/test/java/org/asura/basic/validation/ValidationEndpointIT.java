package org.asura.basic.validation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("两层校验：Controller 层与 Service 层")
class ValidationEndpointIT {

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

    /** 状态码必须由调用方点名：这里验的正是"哪个异常该映射成哪个码"，不能事后 getStatusCode。 */
    private Map<String, Object> get(String uri, int expectedStatus) {
        return client.get().uri(uri).exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(MAP).returnResult().getResponseBody();
    }

    private Map<String, Object> postJson(String uri, String body, int expectedStatus) {
        return client.post().uri(uri).contentType(MediaType.APPLICATION_JSON).body(body).exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(MAP).returnResult().getResponseBody();
    }

    @Test
    @DisplayName("Controller 层：空对象返回 400，msg 里是中文约束提示")
    void controllerLayerRejects() {
        Map<String, Object> body = postJson("/validation/validate", "{}", 400);

        assertThat(body.get("code")).isEqualTo(400);
        assertThat(body.get("msg").toString())
                .contains("名称不能为空")
                .contains("年龄不能为空");
    }

    @Test
    @DisplayName("小数给 age：400 点名 age 与收到的值，不再静默截成 0 通过 @Min(0)")
    void fractionalAgeIsRejected() {
        Map<String, Object> body = postJson("/validation/validate", "{\"name\":\"张三\",\"age\":-0.5}", 400);

        assertThat(body.get("msg").toString())
                .contains("字段 age 只能是整数")
                .contains("-0.5");
        // 兜底 500 或 devtools 的 include-stacktrace 会把 trace 带出来
        assertThat(body).doesNotContainKey("trace");
    }

    @Test
    @DisplayName("Controller 层：合法对象原样返回")
    void controllerLayerAccepts() {
        Map<String, Object> body = postJson("/validation/validate", "{\"name\":\"张三\",\"age\":30}", 200);

        assertThat(((Map<?, ?>) body.get("data")).get("name")).isEqualTo("张三");
    }

    @Test
    @DisplayName("Service 层：不带 @Valid，校验靠 service 自己调，失败也是 400")
    void serviceLayerValidates() {
        Map<String, Object> body = postJson("/validation/save", "{}", 400);

        assertThat(body.get("msg").toString()).contains("名称不能为空");
    }

    @Test
    @DisplayName("Service 层：新增时传 id 会被分组约束挡住")
    void serviceLayerUsesCreateGroup() {
        Map<String, Object> body = postJson("/validation/save",
                "{\"id\":\"caller-supplied\",\"name\":\"张三\",\"age\":30}", 400);

        assertThat(body.get("msg")).isEqualTo("新增时不能指定 id");
    }

    @Test
    @DisplayName("Service 层：合法对象返回成功")
    void serviceLayerAccepts() {
        Map<String, Object> body = postJson("/validation/save", "{\"name\":\"张三\",\"age\":30}", 200);

        assertThat(body.get("data")).isEqualTo("保存成功");
    }

    @Test
    @DisplayName("非法 JSON 不把 Jackson 的原始报错甩给调用方")
    void malformedJson() {
        Map<String, Object> body = postJson("/validation/validate", "{not-json", 400);

        assertThat(body.get("msg")).isEqualTo("请求体格式不正确，需要合法的 JSON");
    }

    @Test
    @DisplayName("不存在的路径是 404，不是 500，msg 里带完整路径")
    void notFound() {
        Map<String, Object> body = get("/no-such-endpoint", 404);

        assertThat(body.get("code")).isEqualTo(404);
        // getResourcePath() 不带前导斜杠，拼接时补一个，否则 msg 是"接口不存在：no-such-endpoint"
        assertThat(body.get("msg")).isEqualTo("接口不存在：/no-such-endpoint");
    }

    @Test
    @DisplayName("方法不支持是 405，不是 500")
    void methodNotAllowed() {
        // 修复前 GET /validation/validate 落到 Exception 兜底：500「服务器内部错误」
        Map<String, Object> body = get("/validation/validate", 405);

        assertThat(body.get("code")).isEqualTo(405);
        assertThat((String) body.get("msg")).contains("GET");
    }

    @Test
    @DisplayName("Content-Type 不对是 415，不是 500")
    void unsupportedMediaType() {
        // 不带 Content-Type 直接发 JSON 体，Boot 抛 HttpMediaTypeNotSupportedException
        Map<String, Object> body = client.post().uri("/validation/validate")
                .body("{\"name\":\"张三\",\"age\":30}")
                .exchange()
                .expectStatus().isEqualTo(415)
                .expectBody(MAP).returnResult().getResponseBody();

        assertThat(body.get("code")).isEqualTo(415);
        assertThat((String) body.get("msg")).contains("application/json");
    }

    @Test
    @DisplayName("缺少必填查询参数是 400 并点名哪个参数，不是 500")
    void missingRequiredParameter() {
        // 修复前这条会落到 Exception 兜底：HTTP 500 +「服务器内部错误」，调用方会当服务故障重试
        Map<String, Object> body = get("/aop/compute?tenantId=t1", 400);

        assertThat(body.get("code")).isEqualTo(400);
        assertThat(body.get("msg")).isEqualTo("缺少必填参数：companyId");
    }

    @Test
    @DisplayName("参数存在但为空串是 400：@RequestParam 的 required 只保证参数在，不保证有值")
    void blankParameterIsRejected() {
        // 修复前 ?tenantId= 返回 200，租户上下文是空的却跑完了一次计算
        Map<String, Object> body = get("/aop/compute?tenantId=&companyId=c1&salaryMonth=2020-01", 400);

        assertThat(body.get("msg")).isEqualTo("租户不能为空");
    }

    @Test
    @DisplayName("薪资月份格式不对是 400：2020-13 这种月份不存在")
    void malformedSalaryMonthIsRejected() {
        Map<String, Object> body = get("/aop/compute?tenantId=t1&companyId=c1&salaryMonth=2020-13", 400);

        assertThat(body.get("msg")).isEqualTo("薪资月份格式应为 yyyy-MM");
    }

    @Test
    @DisplayName("名称超长是 400：改前 1MB 的 name 会被接收并原样回显")
    void tooLongNameIsRejected() {
        Map<String, Object> body = postJson("/validation/validate",
                "{\"name\":\"" + "a".repeat(65) + "\",\"age\":30}", 400);

        assertThat(body.get("msg")).isEqualTo("名称不能超过 64 个字符");
    }

    @Test
    @DisplayName("Accept 无可用格式时 406 也带 JSON body，不是空响应")
    void notAcceptableCarriesBody() {
        String body = client.get().uri("/audit/add")
                .accept(MediaType.APPLICATION_XML)
                .exchange()
                .expectStatus().isEqualTo(406)
                .expectBody(String.class).returnResult().getResponseBody();

        // 修复前 Content-Length: 0，调用方拿到一个连说明都没有的响应
        assertThat(body).contains("\"code\":406");
    }
}
