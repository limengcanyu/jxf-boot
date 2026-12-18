package org.asura.arthas.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.asura.arthas.domain.Money;
import org.asura.arthas.domain.Quote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 请求/响应 DTO 的映射。
 *
 * <p>{@link QuoteResponse} 里"分"和"元"两套值并排返回，是最容易写错的地方：
 * 把 {@code totalCents} 填成 {@code toYuan()} 编译得过、JSON 里看也像个数字，
 * 只有断言具体值才发现前后端差 100 倍。
 */
class ResponseMappingTest {

    @Test
    @DisplayName("QuoteResponse：六个字段一一对应，分与元各就各位")
    void mapsQuote() {
        Quote quote = new Quote(new Money(6997), 15, new Money(5948), 5);

        QuoteResponse response = QuoteResponse.from(quote);

        assertThat(response).isEqualTo(new QuoteResponse(6997, "69.97", 15, 5948, "59.48", 5));
    }

    @Test
    @DisplayName("QuoteResponse：零元也格式化成两位小数，不能输出 \"0\"")
    void formatsZeroAsTwoDecimals() {
        QuoteResponse response = QuoteResponse.from(new Quote(new Money(0), 0, new Money(0), 0));

        assertThat(response.totalYuan()).isEqualTo("0.00");
        assertThat(response.subtotalYuan()).isEqualTo("0.00");
    }

    @Test
    @DisplayName("入参 DTO 只是载体：不校验、不改值，校验交给 jakarta.validation")
    void requestRecordsCarryValues() {
        QuoteLineRequest line = new QuoteLineRequest("A-1", 1999L, 3);
        QuoteRequest request = new QuoteRequest(List.of(line));

        assertThat(request.lines()).containsExactly(line);
        assertThat(line.unitPriceCents()).isEqualTo(1999);
        assertThat(line.quantity()).isEqualTo(3);
    }

    @Test
    @DisplayName("两个诊断响应记录按声明顺序暴露字段")
    void diagnosticResponsesCarryValues() {
        PingResponse ping = new PingResponse(true, "asura-arthas", 42);
        DiagnosticsStateResponse state = new DiagnosticsStateResponse(
                "asura-arthas", "agent-1", 3658, 8563, null, false, 0, 42);

        assertThat(ping).isEqualTo(new PingResponse(true, "asura-arthas", 42));
        assertThat(state.agentId()).isEqualTo("agent-1");
        assertThat(state.tunnelServer()).isNull();
        assertThat(state.uptimeSeconds()).isEqualTo(42);
    }
}