package org.asura.template.config;

import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

/**
 * RestTemplate 示例配置。
 *
 * <p>必须显式设超时。原来只有 {@code new RestTemplateBuilder().build()}，读超时是"无限等"：
 * 下游半死不活（TCP 连上了但一个字节也不回）时，调用线程会一直挂在 socket 读上，
 * 线程池被逐个占满，最后整个服务不可用——而日志里什么都看不到，因为请求还没返回。
 * 这类故障排查时最费时间：没有异常、没有堆栈，只有线程 dump 里一堆 {@code socketRead0}。</p>
 *
 * <p>连接超时 3 秒、读超时 10 秒是面向"内网 HTTP 依赖"的常见取值：连接超时短，是为了在
 * DNS/网络不可达时快速失败；读超时长一些，给慢接口留余量。真实项目应当按下游 SLA 调整，
 * 并且用不同 RestTemplate 实例区分快慢接口，不要一个值套全部。</p>
 */
@Configuration
public class RestTemplateConfig {

    /** 建立 TCP 连接的超时时间。 */
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

    /** 等待响应的超时时间。 */
    static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    @Bean
    public RestTemplate restTemplate() {
        return build(CONNECT_TIMEOUT, READ_TIMEOUT);
    }

    /**
     * 按指定超时构造 RestTemplate。
     *
     * <p>抽出来是为了让测试能用几百毫秒的超时去撞一个故意变慢的桩服务——只断言"配置里写了 3 秒"
     * 证明不了超时真的生效（走过 {@code RestTemplateBuilder} 之后到底落到哪个 RequestFactory、
     * 有没有被后面的 customizer 覆盖，只有真发一次请求才知道）。</p>
     *
     * <p>公开出来也是给真实项目用的：快接口和慢接口应该用两套超时，共用一个 bean 里的常量做不到。</p>
     */
    public static RestTemplate build(Duration connectTimeout, Duration readTimeout) {
        return new RestTemplateBuilder()
                .connectTimeout(connectTimeout)
                .readTimeout(readTimeout)
                .build();
    }
}
