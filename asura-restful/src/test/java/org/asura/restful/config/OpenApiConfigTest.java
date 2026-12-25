package org.asura.restful.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenAPI 文档元信息：标题与版本是 /v3/api-docs 的门面，返回 null 会让整份文档变空。
 */
class OpenApiConfigTest {

    @Test
    @DisplayName("文档元信息带标题、版本与带端口的 server url")
    void documentsTitleVersionAndServerUrl() {
        OpenAPI openAPI = new OpenApiConfig("18080", "/api", "1.6.6-SNAPSHOT").customOpenAPI();

        assertThat(openAPI).isNotNull();
        Info info = openAPI.getInfo();
        assertThat(info.getTitle()).isEqualTo("Asura RESTful API");
        assertThat(info.getVersion()).isEqualTo("1.6.6-SNAPSHOT");
        // url 必须拼上真实端口与 context-path，硬编码 /api 时 Swagger UI 的"试一试"全打到 8080
        assertThat(openAPI.getServers()).singleElement()
                .satisfies(server -> assertThat(server.getUrl()).isEqualTo("http://localhost:18080/api"));
    }
}