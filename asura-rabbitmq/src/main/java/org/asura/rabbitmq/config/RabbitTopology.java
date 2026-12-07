package org.asura.rabbitmq.config;

/**
 * 交换机、队列、路由键的唯一定义处。
 *
 * <p>名字散落在监听器注解、发送代码、测试里时，改一个队列名就是全仓搜索；集中成常量后
 * 改一处即可，测试也能直接引用。</p>
 */
public final class RabbitTopology {

    private RabbitTopology() {
    }

    /** 订单事件交换机（topic）：订单服务只往这里发，不关心谁消费。 */
    public static final String ORDER_EXCHANGE = "asura.order.exchange";
    public static final String ORDER_QUEUE = "asura.order.queue";
    public static final String ORDER_ROUTING_KEY = "order.created";

    /** 订单死信：消费失败且重试耗尽的消息进这里，留待人工或补偿任务处理。 */
    public static final String ORDER_DLX = "asura.order.dlx";
    public static final String ORDER_DLQ = "asura.order.dlq";
    public static final String ORDER_DLQ_ROUTING_KEY = "order.dead";

    /** 库存处理结果交换机。 */
    public static final String STOCK_EXCHANGE = "asura.stock.exchange";
    public static final String STOCK_RESULT_QUEUE = "asura.stock.result.queue";
    public static final String STOCK_ROUTING_KEY = "stock.result";

    /** 广播通知（fanout）：路由键被忽略，绑定到它的每个队列都会收到一份。 */
    public static final String NOTICE_EXCHANGE = "asura.notice.exchange";
    public static final String NOTICE_MAIL_QUEUE = "asura.notice.mail.queue";
    public static final String NOTICE_PUSH_QUEUE = "asura.notice.push.queue";
}
