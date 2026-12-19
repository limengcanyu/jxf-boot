package org.asura.knife4j.config;

import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 文档信息。
 *
 * <p>只声明 {@code OpenAPI} 一个 bean，不碰 springdoc 的分组配置：
 * 分组（{@code GroupedOpenApi}）在这套版本组合下会把 knife4j 的增强路径引出来，
 * 而那条路径在 springdoc 3.2.1 上必然失败，见 README 第 5 节。
 *
 * <p>{@code servers.url} 从 {@code server.port} 拼，不再硬编码端口——
 * 原来文档里写死 {@code localhost:8080}，改了端口文档里的"试一试"就打到别处。
 */
@Configuration
public class OpenApiConfig {

    private final String serverUrl;

    public OpenApiConfig(@Value("${server.port:8177}") String serverPort,
                         @Value("${server.servlet.context-path:}") String contextPath) {
        this.serverUrl = "http://localhost:" + serverPort + contextPath;
    }

    @Bean
    public OpenAPI knife4jOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("asura-knife4j OpenAPI 示例")
                        .version("1.0.0")
                        .description("""
                                演示 knife4j 4.5.0 + springdoc 3.2.1 在 Spring Boot 4 上的可用范围：
                                UI 可用、服务端增强不可用。覆盖 @Tag / @Operation / @Parameter /
                                @ApiResponse / @Schema 五种注解，以及 @PathVariable / @RequestParam /
                                @RequestHeader / @RequestBody / @ModelAttribute 五种参数绑定方式。""")
                        .contact(new Contact().name("Asura Team").email("support@asura.org"))
                        .license(new License()
                                .name("Apache 2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0")))
                .servers(List.of(new Server().url(serverUrl).description("本地开发服务器")));
    }
}