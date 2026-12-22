package org.asura.rabbitmq.web;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.asura.rabbitmq.config.RabbitTopology;
import org.asura.rabbitmq.domain.Order;
import org.asura.rabbitmq.exception.BlankNoticeException;
import org.asura.rabbitmq.service.OrderService;
import org.asura.rabbitmq.service.ReliablePublisher;
import org.asura.rabbitmq.web.dto.CreateOrderRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 订单与通知接口。
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final ReliablePublisher publisher;

    /** 下单：落库后发消息，返回 202 表示已受理，库存处理是异步的。 */
    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Order create(@Valid @RequestBody CreateOrderRequest request) {
        return orderService.create(request.itemName(), request.quantity(), request.amount());
    }

    @GetMapping("/orders/{id}")
    public Order get(@PathVariable String id) {
        return orderService.require(id);
    }

    /**
     * 广播通知：fanout 交换机会把消息投给邮件与推送两个队列。
     *
     * <p>{@code message} 为空白直接 400：空串也能被 fanout 正常投递，消费端收到空通知，
     * 而调用方从 202 里看不出自己发了个寂寞。</p>
     */
    @PostMapping("/notices")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public NoticeResult broadcast(@RequestParam String message) {
        // @RequestParam 默认 required=true，缺参在进方法前就是 400，这里只需对付"传了但是空白"
        if (message.isBlank()) {
            throw new BlankNoticeException();
        }
        String messageId = publisher.publish(RabbitTopology.NOTICE_EXCHANGE, "", message);
        return new NoticeResult(messageId);
    }

    /**
     * 广播结果。
     *
     * @param messageId broker 确认的消息 ID，便于排查
     */
    public record NoticeResult(String messageId) {
    }
}
