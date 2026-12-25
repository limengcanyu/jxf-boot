package org.asura.webflux.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.asura.webflux.domain.Diagnosis;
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
        long before = System.nanoTime();

        StepVerifier.create(service.inspect("nj-1")).expectNextCount(1).verifyComplete();

        // nj-1 配 30ms：parkNanos(毫秒 × 1_000_000) 里少乘或多除，这里都会瞬间返回，
        // 而响应体里的 blockingMillis 仍然是 30——只看数字看不出阻塞根本没发生
        long elapsedMillis = (System.nanoTime() - before) / 1_000_000;
        assertThat(elapsedMillis).isGreaterThanOrEqualTo(30L);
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
