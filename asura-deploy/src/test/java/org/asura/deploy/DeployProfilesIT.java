package org.asura.deploy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.web.servlet.client.RestTestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * profile 是否真的进到了应用里。
 *
 * <p>这个模块演示的是"把一个 jar 塞进容器、用环境变量控制它"，所以最该验证的不是
 * {@code contextLoads}，而是"外部传进来的 profile 有没有反映到运行时行为上"。
 * 早期两份 properties 只写了一行没人读的 {@code env.current}，配没配对从外部完全看不出来。
 *
 * <p>现在 {@code /hello} 会把 {@code env} 回显出来，于是同一份代码换 profile 就能看到区别。
 * 用 {@link SpringApplicationBuilder} 起两个独立上下文而不是 {@code @SpringBootTest}，
 * 是因为要在同一个测试里跑两套 profile——{@code @ActiveProfiles} 一个类只能配一个。
 */
class DeployProfilesIT {

    /**
     * 上下文是自己起的（不是 {@code @SpringBootTest}），所以只建一个不绑 baseUrl 的客户端，
     * 每条请求用绝对 URL 打过去。
     */
    private static final RestTestClient CLIENT = RestTestClient.bindToServer().build();

    @Test
    @DisplayName("dev profile 下 /hello 回显 env=dev")
    void devProfileIsApplied() {
        try (ConfigurableApplicationContext context = start("dev")) {
            assertThat(readEnv(context)).isEqualTo("dev");
        }
    }

    @Test
    @DisplayName("prd profile 下 /hello 回显 env=prd，且时间戳带时区")
    void prdProfileIsApplied() {
        try (ConfigurableApplicationContext context = start("prd")) {
            String body = CLIENT.get().uri(url(context)).exchange()
                    .expectBody(String.class).returnResult().getResponseBody();
            assertThat(body).contains("\"env\":\"prd\"");
            // OffsetDateTime 序列化出来必须带 offset（Z 或 +08:00），
            // 容器里默认 UTC，配了 TZ 就是本地时区，两种都算对，只要不是裸 LocalDateTime
            assertThat(body).matches("(?s).*\"at\":\"[^\"]*(Z|[+-]\\d{2}:\\d{2})\".*");
        }
    }

    private ConfigurableApplicationContext start(String profile) {
        // 端口一律走命令行参数：properties 文件里的 8160 会盖住低优先级的默认值
        return new SpringApplicationBuilder(AsuraDeployApplication.class)
                .run("--server.port=0", "--spring.profiles.active=" + profile);
    }

    @Test
    @DisplayName("PROFILE 环境变量能驱动 profile —— 容器里走的是这条路，不是命令行参数")
    void profileEnvironmentVariableIsHonoured() {
        // deployment 用的是 -e PROFILE=prd，而上面两条测试传的是 --spring.profiles.active。
        // 两者不等价：前者要靠 application.properties 里的 ${PROFILE:dev} 占位符解析出来。
        // 占位符写错（键名拼错、少了默认值）时，命令行那条路仍然全绿，容器里却永远停在 dev。
        System.setProperty("PROFILE", "prd");
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AsuraDeployApplication.class)
                .run("--server.port=0")) {
            assertThat(readEnv(context)).isEqualTo("prd");
        } finally {
            System.clearProperty("PROFILE");
        }
    }

    @Test
    @DisplayName("PROFILE 传了不存在的名字时应用照起，env 回落成 unknown")
    void unknownProfileFallsBackToUnknown() {
        // 这是刻意的降级：profile 名字打错不该让 Pod 起不来。但也意味着
        // "返回 unknown" 本身就是"profile 名字不对"的信号——不要把它当成正常值。
        System.setProperty("PROFILE", "no-such-profile");
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(AsuraDeployApplication.class)
                .run("--server.port=0")) {
            assertThat(context.isActive()).isTrue();
            assertThat(readEnv(context)).isEqualTo("unknown");
        } finally {
            System.clearProperty("PROFILE");
        }
    }

    private String url(ConfigurableApplicationContext context) {
        String port = context.getEnvironment().getProperty("local.server.port", "0");
        return "http://localhost:" + port + "/hello";
    }

    private String readEnv(ConfigurableApplicationContext context) {
        String body = CLIENT.get().uri(url(context)).exchange()
                .expectBody(String.class).returnResult().getResponseBody();
        assertThat(body).isNotNull();
        int start = body.indexOf("\"env\":\"") + 7;
        return body.substring(start, body.indexOf('"', start));
    }

}