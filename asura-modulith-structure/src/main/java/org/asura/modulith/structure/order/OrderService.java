package org.asura.modulith.structure.order;

import org.asura.modulith.structure.order.dto.OrderView;
import org.asura.modulith.structure.order.dto.PlaceOrderRequest;
import org.asura.modulith.structure.shared.event.OrderPlacedEvent;
import org.asura.modulith.structure.shared.exception.OrderNotFoundException;
import org.asura.modulith.structure.user.api.UserApi;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 下单。
 * <p>
 * 两步跨越了两种通信方式：
 * <ol>
 *   <li>校验下单人：<b>同步</b>调用 {@link UserApi}，因为"用户不存在"必须立刻失败，
 *       不能让一个无效订单先进库再靠事件回滚。</li>
 *   <li>扣库存：<b>异步</b>事件，库存模块自己决定成功还是失败，订单只等结果事件。</li>
 * </ol>
 * 事件必须在事务内发布，Modulith 的事件发布注册表才能把它和这次提交绑在一起，
 * 做到"订单提交成功 ⇔ 事件一定被投递"。
 */
@Service
public class OrderService {

    private final OrderRepository repository;
    private final UserApi userApi;
    private final ApplicationEventPublisher events;

    public OrderService(OrderRepository repository, UserApi userApi, ApplicationEventPublisher events) {
        this.repository = repository;
        this.userApi = userApi;
        this.events = events;
    }

    @Transactional
    public OrderView place(PlaceOrderRequest request) {
        userApi.requireExists(request.userId());

        long orderId = repository.insert(request.userId(), request.productId(), request.quantity(),
                OrderStatus.PENDING);
        events.publishEvent(new OrderPlacedEvent(orderId, request.userId(), request.productId(),
                request.quantity()));

        return require(orderId);
    }

    public OrderView require(long orderId) {
        return repository.findById(orderId).map(OrderView::from)
                .orElseThrow(() -> new OrderNotFoundException(orderId));
    }
}
