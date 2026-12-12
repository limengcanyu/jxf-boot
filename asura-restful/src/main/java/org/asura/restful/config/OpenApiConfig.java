package org.asura.restful.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    private final String serverUrl;

    /** 与 application.yaml 同一个来源，落版时不至于文档写 1.0.0、/health 写别的 */
    private final String version;

    /** 服务器的 url 拼完整（含 context-path），原来硬编码了 {@code /api} */
    public OpenApiConfig(@Value("${server.port:8080}") String serverPort,
                         @Value("${server.servlet.context-path:}") String contextPath,
                         @Value("${asura.restful.version:unknown}") String version) {
        this.serverUrl = "http://localhost:" + serverPort + contextPath;
        this.version = version;
    }

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Asura RESTful API")
                        .version(version)
                        .description("RESTful API 示例：用户与订单的 CRUD、统一响应体、分页与统一异常出口")
                        .contact(new Contact().name("Asura Team").email("support@asura.org"))
                        .license(new License()
                                .name("Apache 2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0")))
                .servers(List.of(new Server().url(serverUrl).description("本地开发服务器")));
    }
}
