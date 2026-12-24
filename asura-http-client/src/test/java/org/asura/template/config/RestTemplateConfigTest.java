package org.asura.template.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RestTemplate 的构造。
 *
 * <p>这里只钉"bean 能被建出来、用的是配置里的那套超时"；超时到底会不会真的把请求掐断，
 * 由 {@code HttpClientIT} 撞一个故意变慢的桩服务来验证——只读配置字段证明不了这件事。</p>
 */
class RestTemplateConfigTest {

    @Test
    @DisplayName("bean 用的是 3 秒连接 / 10 秒读，不是默认的无限等")
    void beanUsesDocumentedTimeouts() {
        assertThat(RestTemplateConfig.CONNECT_TIMEOUT).isEqualTo(Duration.ofSeconds(3));
        assertThat(RestTemplateConfig.READ_TIMEOUT).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    @DisplayName("@Bean 方法本身能产出可用实例：返回 null 时容器照样启动，第一次请求才炸")
    void beanMethodProducesUsableInstance() {
        RestTemplate template = new RestTemplateConfig().restTemplate();

        assertThat(template).isNotNull();
        assertThat(template.getRequestFactory()).isNotNull();
        assertThat(template.getMessageConverters()).isNotEmpty();
    }

    @Test
    @DisplayName("构造出来的 RestTemplate 带请求工厂和 Jackson 转换器，能直接用")
    void buildProducesUsableTemplate() {
        RestTemplate template = RestTemplateConfig.build(Duration.ofMillis(200), Duration.ofMillis(300));

        ClientHttpRequestFactory factory = template.getRequestFactory();
        assertThat(factory).isNotNull();
        // Spring 7 把 Jackson 转换器换成了 JacksonJsonHttpMessageConverter（名字变了但职责相同），
        // 所以这里按"有 JSON 转换器"断言，不写死实现类
        assertThat(template.getMessageConverters())
                .anyMatch(converter -> converter.getClass().getSimpleName().contains("Json"));
    }
}
