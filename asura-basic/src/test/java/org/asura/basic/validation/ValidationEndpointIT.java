package org.asura.basic.validation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@DisplayName("两层校验：Controller 层与 Service 层")
class ValidationEndpointIT {

    @Autowired
    private TestRestTemplate rest;

    private HttpEntity<String> json(String body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(body, headers);
    }

    @Test
    @DisplayName("Controller 层：空对象返回 400，msg 里是中文约束提示")
    void controllerLayerRejects() {
        var response = rest.postForEntity("/validation/validate", json("{}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString())
                .contains("名称不能为空")
                .contains("年龄不能为空");
    }

    @Test
    @DisplayName("小数给 age：400 点名 age 与收到的值，不再静默截成 0 通过 @Min(0)")
    void fractionalAgeIsRejected() {
        var response = rest.postForEntity("/validation/validate",
                json("{\"name\":\"张三\",\"age\":-0.5}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString())
                .contains("字段 age 只能是整数")
                .contains("-0.5");
        // 兜底 500 或 devtools 的 include-stacktrace 会把 trace 带出来
        assertThat(response.getBody()).doesNotContainKey("trace");
    }

    @Test
    @DisplayName("Controller 层：合法对象原样返回")
    void controllerLayerAccepts() {
        var response = rest.postForEntity("/validation/validate",
                json("{\"name\":\"张三\",\"age\":30}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(((Map<?, ?>) response.getBody().get("data")).get("name")).isEqualTo("张三");
    }

    @Test
    @DisplayName("Service 层：不带 @Valid，校验靠 service 自己调，失败也是 400")
    void serviceLayerValidates() {
        var response = rest.postForEntity("/validation/save", json("{}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg").toString()).contains("名称不能为空");
    }

    @Test
    @DisplayName("Service 层：新增时传 id 会被分组约束挡住")
    void serviceLayerUsesCreateGroup() {
        var response = rest.postForEntity("/validation/save",
                json("{\"id\":\"caller-supplied\",\"name\":\"张三\",\"age\":30}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg")).isEqualTo("新增时不能指定 id");
    }

    @Test
    @DisplayName("Service 层：合法对象返回成功")
    void serviceLayerAccepts() {
        var response = rest.postForEntity("/validation/save",
                json("{\"name\":\"张三\",\"age\":30}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().get("data")).isEqualTo("保存成功");
    }

    @Test
    @DisplayName("非法 JSON 不把 Jackson 的原始报错甩给调用方")
    void malformedJson() {
        var response = rest.postForEntity("/validation/validate", json("{not-json"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg")).isEqualTo("请求体格式不正确，需要合法的 JSON");
    }

    @Test
    @DisplayName("不存在的路径是 404，不是 500，msg 里带完整路径")
    void notFound() {
        var response = rest.getForEntity("/no-such-endpoint", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody().get("code")).isEqualTo(404);
        // getResourcePath() 不带前导斜杠，拼接时补一个，否则 msg 是"接口不存在：no-such-endpoint"
        assertThat(response.getBody().get("msg")).isEqualTo("接口不存在：/no-such-endpoint");
    }

    @Test
    @DisplayName("方法不支持是 405，不是 500")
    void methodNotAllowed() {
        // 修复前 GET /validation/validate 落到 Exception 兜底：500「服务器内部错误」
        var response = rest.getForEntity("/validation/validate", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(405);
        assertThat(response.getBody().get("code")).isEqualTo(405);
        assertThat((String) response.getBody().get("msg")).contains("GET");
    }

    @Test
    @DisplayName("Content-Type 不对是 415，不是 500")
    void unsupportedMediaType() {
        // 不带 Content-Type 直接发 JSON 体，Boot 抛 HttpMediaTypeNotSupportedException
        var response = rest.postForEntity("/validation/validate",
                new HttpEntity<>("{\"name\":\"张三\",\"age\":30}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(415);
        assertThat(response.getBody().get("code")).isEqualTo(415);
        assertThat((String) response.getBody().get("msg")).contains("application/json");
    }

    @Test
    @DisplayName("缺少必填查询参数是 400 并点名哪个参数，不是 500")
    void missingRequiredParameter() {
        // 修复前这条会落到 Exception 兜底：HTTP 500 +「服务器内部错误」，调用方会当服务故障重试
        var response = rest.getForEntity("/aop/compute?tenantId=t1", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("code")).isEqualTo(400);
        assertThat(response.getBody().get("msg")).isEqualTo("缺少必填参数：companyId");
    }

    @Test
    @DisplayName("参数存在但为空串是 400：@RequestParam 的 required 只保证参数在，不保证有值")
    void blankParameterIsRejected() {
        // 修复前 ?tenantId= 返回 200，租户上下文是空的却跑完了一次计算
        var response = rest.getForEntity("/aop/compute?tenantId=&companyId=c1&salaryMonth=2020-01", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg")).isEqualTo("租户不能为空");
    }

    @Test
    @DisplayName("薪资月份格式不对是 400：2020-13 这种月份不存在")
    void malformedSalaryMonthIsRejected() {
        var response = rest.getForEntity("/aop/compute?tenantId=t1&companyId=c1&salaryMonth=2020-13", Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg")).isEqualTo("薪资月份格式应为 yyyy-MM");
    }

    @Test
    @DisplayName("名称超长是 400：改前 1MB 的 name 会被接收并原样回显")
    void tooLongNameIsRejected() {
        var response = rest.postForEntity("/validation/validate",
                json("{\"name\":\"" + "a".repeat(65) + "\",\"age\":30}"), Map.class);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody().get("msg")).isEqualTo("名称不能超过 64 个字符");
    }

    @Test
    @DisplayName("Accept 无可用格式时 406 也带 JSON body，不是空响应")
    void notAcceptableCarriesBody() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(java.util.List.of(MediaType.APPLICATION_XML));

        var response = rest.exchange("/audit/add", HttpMethod.GET, new HttpEntity<>(headers), String.class);

        assertThat(response.getStatusCode().value()).isEqualTo(406);
        // 修复前 Content-Length: 0，调用方拿到一个连说明都没有的响应
        assertThat(response.getBody()).contains("\"code\":406");
    }
}
