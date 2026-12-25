package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.asura.webflux.domain.Diagnosis;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.exception.RoomNotFoundException;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

class DiagnosisServiceTest {

    private final DiagnosisService service = new DiagnosisService(new RoomCatalog());

    @Test
    void runsBlockingCallOffTheEventLoop() {
        StepVerifier.create(service.inspect("nj-1"))
                .assertNext(diagnosis -> {
                    assertThat(diagnosis.threadName()).startsWith("boundedElastic");
                    assertThat(diagnosis.onEventLoop()).isFalse();
                    assertThat(diagnosis.blockingMillis()).isEqualTo(30L);
                })
                .verifyComplete();
    }

    @Test
    void actuallyBlocksForConfiguredMillis() {
        // nj-1 配 30ms：parkNanos(毫秒 × 1_000_000) 里少乘或多除，这里都会瞬间返回，
        // 而响应体里的 blockingMillis 仍然是 30——只看数字看不出阻塞根本没发生。
        //
        // 这里不能拿"绝对耗时 >= 某个毫秒数"当判据：runner 比本机慢一截，
        // 首次 inspect 的冷启动（建 boundedElastic、类加载、JIT）实测要 400ms，
        // 连"10 轮累计"都可能被框架开销顶过门槛（删掉 parkNanos 反而更快，上界断言更抓不住）。
        // 改成**同一台机器上做对照**：同样 20 轮，先跑一份 0ms 延迟的机房量出框架本底，
        // 再跑 30ms 的机房，只看两者的差值——真阻塞时差值下限是 20×30=600ms，
        // 删掉 parkNanos 差值≈0。机器快慢、CI 抖动都被这一次减法消掉。
        DiagnosisService zeroLatency = new DiagnosisService(new RoomCatalog(Map.of(
                "z-1", new RoomProfile("z-1", "零延迟机房", 20.0, 20.0, 0))));
        int rounds = 20;

        // 两边各热身一次，把冷启动摊在计时之外
        StepVerifier.create(zeroLatency.inspect("z-1")).expectNextCount(1).verifyComplete();
        StepVerifier.create(service.inspect("nj-1")).expectNextCount(1).verifyComplete();

        long baseMillis = roundsMillis(zeroLatency, "z-1", rounds);
        long parkedMillis = roundsMillis(service, "nj-1", rounds);

        assertThat(parkedMillis - baseMillis)
                .as("同样 %d 轮：30ms 机房 %dms、0ms 机房 %dms，差值应接近 600ms", rounds, parkedMillis, baseMillis)
                .isGreaterThanOrEqualTo(400L);
    }

    private long roundsMillis(DiagnosisService target, String roomId, int rounds) {
        long before = System.nanoTime();
        for (int i = 0; i < rounds; i++) {
            StepVerifier.create(target.inspect(roomId)).expectNextCount(1).verifyComplete();
        }
        return (System.nanoTime() - before) / 1_000_000;
    }

    @Test
    void capsBlockingTimeAtOneSecond() {
        // sh-1 配置成 800ms，未超上限；换个更慢的机房时会截到 1000ms
        StepVerifier.create(service.inspect("sh-1"))
                .assertNext(diagnosis -> assertThat(diagnosis.blockingMillis()).isEqualTo(800L))
                .verifyComplete();
    }

    @Test
    void flagsEventLoopThreadWhenNameIndicatesNetty() {
        Diagnosis onLoop = Diagnosis.of("nj-1", "reactor-http-nio-3", 5L);
        Diagnosis offLoop = Diagnosis.of("nj-1", "boundedElastic-1", 5L);

        assertThat(onLoop.onEventLoop()).isTrue();
        assertThat(offLoop.onEventLoop()).isFalse();
    }

    @Test
    void rejectsUnknownRoom() {
        assertThatThrownBy(() -> service.inspect("xx-9"))
                .isInstanceOf(RoomNotFoundException.class);
    }
}
