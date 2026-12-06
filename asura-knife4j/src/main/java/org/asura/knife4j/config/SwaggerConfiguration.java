package org.asura.knife4j.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 文档配置（Springdoc，替代原 Springfox Docket）。
 */
@Configuration
public class SwaggerConfiguration {

    @Bean
    public OpenAPI defaultOpenApi() {
        return new OpenAPI().info(new Info()
                .title("swagger-bootstrap-ui-demo RESTful APIs")
                .description("# swagger-bootstrap-ui-demo RESTful APIs")
                .termsOfService("http://www.xx.com/")
                .contact(new Contact().name("Contact Name").url("Contact Url").email("xx@qq.com"))
                .version("1.0"));
    }
}
