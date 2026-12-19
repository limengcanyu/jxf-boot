package org.asura.disruptor.controller;

import org.asura.disruptor.exception.BufferFullException;
import org.asura.disruptor.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 接口层契约。
 *
 * <p>三个状态码各有含义，不能混：<b>202</b> = 进环了但还没消费，<b>400</b> = 请求本身不合法，
 * <b>429</b> = 环满、服务端让你退避。整改前 429 是从 JDK 的
 * {@code RejectedExecutionException} 硬 catch 出来的，400 根本不存在。
 */
@SpringBootTest
@AutoConfigureMockMvc
class DisruptorControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("发布成功返回 202 和消息 id")
    void publishReturns202() throws Exception {
        mockMvc.perform(post("/api/disruptor/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"order\",\"payload\":\"hello\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.id").isNumber());
    }

    @Test
    @DisplayName("type 为空返回 400，不把无类型消息塞进环里")
    void blankTypeIs400() throws Exception {
        mockMvc.perform(post("/api/disruptor/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"  \",\"payload\":\"hello\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"));
    }

    @Test
    @DisplayName("请求体里根本没有 type 字段也返回 400")
    void missingTypeIs400() throws Exception {
        // 与「type 是空白」是两条分支：缺字段时是 null，不 short-circuit 到 isBlank() 就会 NPE 变 500
        mockMvc.perform(post("/api/disruptor/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":\"hello\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                .andExpect(jsonPath("$.message").value("type 不能为空"));
    }

    @Test
    @DisplayName("stats 返回四个字段，容量取自环本身")
    void statsShape() throws Exception {
        mockMvc.perform(get("/api/disruptor/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bufferSize").value(1024))
                .andExpect(jsonPath("$.processed").isNumber())
                .andExpect(jsonPath("$.failed").isNumber())
                .andExpect(jsonPath("$.remainingCapacity").isNumber());
    }

    @Test
    @DisplayName("环满异常映射成 429，不是 500")
    void bufferFullMapsTo429() {
        // 429 要走真环满很难构造（MockMvc 下没法卡住消费者），
        // 这里直接验证映射规则，环满的触发由 DisruptorPipelineTest 覆盖
        ResponseEntity<?> response = new GlobalExceptionHandler()
                .handleBufferFull(new BufferFullException("Disruptor 缓冲区已满，拒绝消息 type=order"));

        assertThat(response.getStatusCode().value()).isEqualTo(429);
    }

    @Test
    @DisplayName("没有请求体时 400 且仍是统一信封")
    void missingBodyUsesSameEnvelope() throws Exception {
        mockMvc.perform(post("/api/disruptor/messages")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                .andExpect(jsonPath("$.message").value("请求体缺失或不是合法的 JSON"));
    }

    @Test
    @DisplayName("JSON 语法错时 400 且仍是统一信封，不漏 Spring 默认的错误体")
    void malformedJsonUsesSameEnvelope() throws Exception {
        mockMvc.perform(post("/api/disruptor/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad-request"))
                // Spring 默认体会带 timestamp/path，这两个字段出现就说明没走我们的 handler
                .andExpect(jsonPath("$.timestamp").doesNotExist())
                .andExpect(jsonPath("$.path").doesNotExist());
    }
}
