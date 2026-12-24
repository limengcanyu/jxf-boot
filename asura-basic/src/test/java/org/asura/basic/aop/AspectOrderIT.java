package org.asura.basic.aop;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 切面是否真的执行、顺序是否由 {@code @Order} 决定。
 *
 * <p>整改前四个切面都是 debug + 同一个 {@code @Order(-100)}，日志里一行都看不到，
 * 顺序也没人验证过。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("切面：执行、顺序、异常链路")
class AspectOrderIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @SuppressWarnings("rawtypes")
    private Map get(String uri, int expectedStatus) {
        return client.get().uri(uri).exchange()
                .expectStatus().isEqualTo(expectedStatus)
                .expectBody(Map.class).returnResult().getResponseBody();
    }

    @Test
    @DisplayName("正常请求把四层切面全走一遍，且 Controller 层在内、Service 层也在内")
    void allAspectsRun(CapturedOutput output) {
        Map body = get("/aop/compute?tenantId=tenant_001&companyId=company_001&salaryMonth=2020-01", 200);

        assertThat(body.get("data")).isEqualTo("compute successfully");

        assertThat(output).contains("[AOP-L1] ControllerLayer 进入");
        assertThat(output).contains("[AOP-L2] compute 参数 tenantId=tenant_001");
        assertThat(output).contains("[AOP-S1] ServiceLayer 进入");
        assertThat(output).contains("[AOP-S2] SampleService.compute 进入");
    }

    @Test
    @DisplayName("层切面（-100）在外、方法切面（-50）在内：进入顺序固定")
    void orderIsDeterministic(CapturedOutput output) {
        get("/aop/compute?tenantId=t&companyId=c&salaryMonth=2020-01", 200);

        String log = output.getAll();
        // 层切面的 around 前置先于方法切面的参数日志
        assertThat(log.indexOf("[AOP-L1] ControllerLayer around 前置"))
                .isLessThan(log.indexOf("[AOP-L2] compute 参数"));
        // 返回时方法切面先返回，层切面的 around 后置在最后
        assertThat(log.indexOf("[AOP-L2] compute around 返回值"))
                .isLessThan(log.indexOf("[AOP-L1] ControllerLayer around 返回值"));
    }

    @Test
    @DisplayName("service 抛异常时，Service 与 Controller 两组 AfterThrowing 都被触发")
    void afterThrowingOnBothLayers(CapturedOutput output) {
        Map body = get("/aop/compute/error?tenantId=t&companyId=c&salaryMonth=2020-01", 500);

        assertThat(body.get("msg")).isEqualTo("服务器内部错误");

        assertThat(output).contains("[AOP-S1] ServiceLayer 抛异常");
        assertThat(output).contains("[AOP-L1] ControllerLayer 抛异常");
        // 方法级切面同样要看到异常：切点是 compute*(..)，两个端点签名一致
        assertThat(output).contains("[AOP-S2] SampleService.compute 抛异常");
        assertThat(output).contains("[AOP-L2] compute 抛异常 tenantId=t");
    }
}
