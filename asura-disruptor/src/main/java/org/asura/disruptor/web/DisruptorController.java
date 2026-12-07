package org.asura.disruptor.web;

import org.asura.disruptor.handler.MessageProcessor;
import org.asura.disruptor.service.MessagePublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.RejectedExecutionException;

@RestController
@RequestMapping("/api/disruptor")
public class DisruptorController {

    private final MessagePublisher publisher;
    private final MessageProcessor processor;

    public DisruptorController(MessagePublisher publisher, MessageProcessor processor) {
        this.publisher = publisher;
        this.processor = processor;
    }

    public record PublishRequest(String type, String payload) {
    }

    /** 返回 202：消息只是进了环，还没被消费 */
    @PostMapping("/messages")
    public ResponseEntity<Map<String, Object>> publish(@RequestBody PublishRequest request) {
        try {
            long id = publisher.publish(request.type(), request.payload());
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("id", id, "status", "accepted"));
        } catch (RejectedExecutionException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("status", "rejected", "message", e.getMessage()));
        }
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return Map.of(
                "processed", processor.processedCount(),
                "failed", processor.failedCount(),
                "remainingCapacity", publisher.remainingCapacity());
    }
}
