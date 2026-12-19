package org.asura.disruptor.controller;

import org.asura.disruptor.dto.DisruptorStatsResponse;
import org.asura.disruptor.dto.PublishRequest;
import org.asura.disruptor.handler.MessageProcessor;
import org.asura.disruptor.service.MessagePublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 发布与观测接口。
 *
 * <p>发布成功返回 <b>202</b> 而不是 200：消息只是进了环，还没被消费。
 * 这个区别不是洁癖——消费是异步的，看到 200 会让人以为业务已经处理完了。
 */
@RestController
@RequestMapping("/api/disruptor")
public class DisruptorController {

    private final MessagePublisher publisher;
    private final MessageProcessor processor;

    public DisruptorController(MessagePublisher publisher, MessageProcessor processor) {
        this.publisher = publisher;
        this.processor = processor;
    }

    @PostMapping("/messages")
    public ResponseEntity<Map<String, Object>> publish(@RequestBody PublishRequest request) {
        if (request.type() == null || request.type().isBlank()) {
            // 原来没有校验，type 为 null 也能入环，消费端只能看到一条无类型消息。
            // 走 IllegalArgumentException -> GlobalExceptionHandler 的 400 分支。
            throw new IllegalArgumentException("type 不能为空");
        }
        long id = publisher.publish(request.type(), request.payload());
        Map<String, Object> body = new HashMap<>();
        body.put("id", id);
        body.put("status", "accepted");
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
    }

    @GetMapping("/stats")
    public DisruptorStatsResponse stats() {
        return new DisruptorStatsResponse(
                processor.processedCount(),
                processor.failedCount(),
                publisher.remainingCapacity(),
                publisher.bufferSize());
    }
}