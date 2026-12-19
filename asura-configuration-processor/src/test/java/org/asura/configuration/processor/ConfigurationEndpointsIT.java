package org.asura.configuration.processor;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 真起应用 + 真 HTTP：application.properties 里的值一路走到响应里。
 *
 * <p>纯单元测试能证明"绑定结果被读到了"，但证明不了"配置文件 → 绑定 → 线程池 → 线程名"
 * 这条链在真实启动流程里是通的。线程名带前缀这一条尤其直观：它是线程池参数的最终产物。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class ConfigurationEndpointsIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private Environment environment;

    @Test
    @DisplayName("application.properties 的值确实进来了（processor.name=rock）")
    void propertiesAreLoadedFromApplicationProperties() {
        assertThat(environment.getProperty("processor.name")).isEqualTo("rock");
        assertThat(environment.getProperty("async.task.thread-name-prefix")).isEqualTo("samuro-");
    }

    @Test
    @DisplayName("/getProcessorName 返回 rock")
    void processorNameEndpoint() {
        ResponseEntity<String> response = restTemplate.getForEntity("/getProcessorName", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("rock");
    }

    @Test
    @DisplayName("/ 返回 welcome here")
    void indexEndpoint() {
        ResponseEntity<String> response = restTemplate.getForEntity("/", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("welcome here");
    }

    @Test
    @DisplayName("/task/pool 打的是配置文件里的 50/60/200/samuro-")
    void poolEndpointReflectsConfiguration() {
        ResponseEntity<String> response = restTemplate.getForEntity("/task/pool", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("core=50")
                .contains("max=60")
                .contains("queue=200")
                .contains("prefix=samuro-");
    }

    @Test
    @DisplayName("/task/run 真的跑在 samuro- 线程上")
    void taskRunsOnConfiguredThreadPool() {
        ResponseEntity<String> response = restTemplate.getForEntity("/task/run?count=2", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("samuro-");
    }

    @Test
    @DisplayName("/task/run?count=0 是 400，越界不交给线程池")
    void taskCountOutOfRangeIsBadRequest() {
        ResponseEntity<String> response = restTemplate.getForEntity("/task/run?count=0", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("count 取值范围 1~20");
    }

    @Test
    @DisplayName("默认 count=3：不传参数也能跑")
    void taskDefaultCount() {
        ResponseEntity<String> response = restTemplate.getForEntity("/task/run", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("samuro-");
    }
}