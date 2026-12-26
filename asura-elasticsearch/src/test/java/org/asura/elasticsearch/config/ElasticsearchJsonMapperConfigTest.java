package org.asura.elasticsearch.config;

import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 直接调 {@code @Bean} 工厂方法本体。
 *
 * <p>为什么不能只靠上下文加载：{@code return null} 在 PIT 下被"Spring 上下文起得来"覆盖住了，
 * 判它存活；而这个 bean 一旦为 null，ES 客户端会退回 Boot 自动配置的 Jackson 2 那一套，
 * 同一个进程两套 JSON 栈——正是这个类要解决的问题。上下文装配不构成判据，方法本体才构成。</p>
 */
@DisplayName("ES 客户端用 Jackson 3 的 JsonpMapper")
class ElasticsearchJsonMapperConfigTest {

    @Test
    @DisplayName("jsonpMapper() 必须真的给出 Jackson3JsonpMapper，不能是 null 或 Jackson 2 那套")
    void jsonpMapperIsJackson3() {
        JsonpMapper mapper = new ElasticsearchJsonMapperConfig().jsonpMapper();

        assertThat(mapper).isInstanceOf(Jackson3JsonpMapper.class);
    }
}