package org.asura.knife4j.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.servers.Server;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenAPI 元数据本身。
 *
 * <p>这个 Bean 返回 null 时容器照样能起（Swagger UI 只是打不开），
 * 只有直接调这个方法才能看出差别；`/v3/api-docs` 的端到端表现由 {@code AsuraKnife4jIT} 覆盖。
 */
class OpenApiConfigTest {

    @Test
    @DisplayName("OpenAPI 元数据填齐：标题、版本、联系人、许可证、同源 servers")
    void openApiIsFilled() {
        OpenAPI api = new OpenApiConfig().knife4jOpenApi();

        assertThat(api).isNotNull();
        assertThat(api.getInfo().getTitle()).isEqualTo("asura-knife4j OpenAPI 示例");
        assertThat(api.getInfo().getVersion()).isEqualTo("1.0.0");
        assertThat(api.getInfo().getDescription()).contains("knife4j 4.5.0");
        assertThat(api.getInfo().getContact().getEmail()).isEqualTo("support@asura.org");
        assertThat(api.getInfo().getLicense().getName()).isEqualTo("Apache 2.0");
        assertThat(api.getServers())
                .as("必须写相对地址「/」：写死 localhost 时局域网打开文档「试一试」会打到他自己的机器")
                .extracting(Server::getUrl)
                .containsExactly("/");
    }
}