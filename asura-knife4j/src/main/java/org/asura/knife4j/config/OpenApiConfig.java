package org.asura.knife4j.config;

import java.util.List;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 文档信息。
 *
 * <p>只声明 {@code OpenAPI} 一个 bean，不碰 springdoc 的分组配置：
 * 分组（{@code GroupedOpenApi}）在这套版本组合下会把 knife4j 的增强路径引出来，
 * 而那条路径在 springdoc 3.2.1 上必然失败，见 README 第 5 节。
 *
 * <p>{@code servers.url} 用相对地址 {@code "/"}，不拼 {@code localhost:端口}。
 * 拼绝对地址的写法只对"本机、开着文档里那个端口、直接用浏览器访问"这一种情形成立：
 * 同事在局域网打开文档，"试一试"会打到他自己的 localhost；挂在反代或 HTTPS 域名下，
 * {@code http://localhost:8177} 是被浏览器按混合内容拦掉的；{@code server.port=0} 的随机端口场景
 * 更是直接写进 {@code http://localhost:0}。相对地址由 Swagger UI 按"文档所在页面"解析，
 * 上面几种情况都对。
 */
@Configuration
public class OpenApiConfig {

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
                // "/" 表示"和文档同源"，OpenAPI 允许 servers[].url 是相对地址
                .servers(List.of(new Server().url("/").description("同源（文档所在的地址）")));
    }
}