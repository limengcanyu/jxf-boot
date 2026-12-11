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

    /** 服务器的 url 拼完整（含 context-path），原来硬编码了 {@code /api} */
    public OpenApiConfig(@Value("${server.port:8080}") String serverPort,
                         @Value("${server.servlet.context-path:}") String contextPath) {
        this.serverUrl = "http://localhost:" + serverPort + contextPath;
    }

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Asura RESTful API")
                        .version("1.0.0")
                        .description("RESTful API 示例：用户与订单的 CRUD、统一响应体、分页与统一异常出口")
                        .contact(new Contact().name("Asura Team").email("support@asura.org"))
                        .license(new License()
                                .name("Apache 2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0")))
                .servers(List.of(new Server().url(serverUrl).description("本地开发服务器")));
    }
}
