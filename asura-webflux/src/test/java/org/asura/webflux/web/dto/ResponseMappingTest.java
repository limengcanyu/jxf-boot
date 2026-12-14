package org.asura.webflux.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.webflux.domain.Diagnosis;
import org.asura.webflux.domain.RoomProfile;
import org.asura.webflux.domain.RoomSummary;
import org.asura.webflux.domain.SensorReading;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 四个 DTO 的 {@code of} 映射。
 *
 * <p>DTO 只是把领域对象拆成响应字段，字段顺序错位（比如把 {@code thresholdCelsius} 写成
 * {@code baselineCelsius}）编译得过、响应也长得正常，只有对着具体值断言才发现。
 * 所以这里刻意让每个字段的值互不相同。
 */
class ResponseMappingTest {

    private static final RoomProfile PROFILE = new RoomProfile("nj-1", "南阳一号机房", 28.0, 24.5, 30);

    @Test
    @DisplayName("RoomViewResponse：六个字段一一对应，degradedExpected 由传入的超时算出")
    void mapsRoomView() {
        RoomViewResponse fast = RoomViewResponse.of(PROFILE, 200);
        RoomViewResponse slow = RoomViewResponse.of(PROFILE, 30);

        assertThat(fast).isEqualTo(new RoomViewResponse("nj-1", "南阳一号机房", 28.0, 24.5, 30, false));
        assertThat(slow.degradedExpected()).as("30ms 下游 vs 30ms 超时：>= 即认为会降级").isTrue();
    }

    @Test
    @DisplayName("RoomSummaryResponse：名称来自配置表，其余字段来自聚合结果")
    void mapsRoomSummary() {
        RoomSummaryResponse response = RoomSummaryResponse.of(PROFILE, new RoomSummary("nj-1", 27.4, false, 2L, "DEGRADED"));

        assertThat(response.name()).isEqualTo("南阳一号机房");
        assertThat(response.celsius()).isEqualTo(27.4);
        assertThat(response.alertCount()).isEqualTo(2L);
        assertThat(response.source()).isEqualTo("DEGRADED");
    }

    @Test
    @DisplayName("SensorReadingResponse：四个字段原样透出，含采样时间戳")
    void mapsSensorReading() {
        SensorReadingResponse response = SensorReadingResponse.of(
                new SensorReading("nj-2", 26.6, true, 1700000000123L));

        assertThat(response).isEqualTo(new SensorReadingResponse("nj-2", 26.6, true, 1700000000123L));
    }

    @Test
    @DisplayName("DiagnosisResponse：线程名与 onEventLoop 一并透出，这是阻塞是否走错线程的证据")
    void mapsDiagnosis() {
        DiagnosisResponse response = DiagnosisResponse.of(new Diagnosis("nj-1", "reactor-http-nio-2", 42, true));

        assertThat(response.threadName()).isEqualTo("reactor-http-nio-2");
        assertThat(response.blockingMillis()).isEqualTo(42);
        assertThat(response.onEventLoop()).isTrue();
    }
}