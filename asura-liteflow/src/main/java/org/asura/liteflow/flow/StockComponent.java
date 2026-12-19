package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.service.StockService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 扣库存节点。这是链上第一个<b>有副作用</b>的节点，所以它必须实现 {@link #rollback()}：
 * 后续节点（支付）失败时，LiteFlow 会反向调用已执行组件的 rollback，把库存还回去。
 */
@LiteflowComponent(id = "stock", name = "扣减库存")
public class StockComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(StockComponent.class);

    private final StockService stockService;

    public StockComponent(StockService stockService) {
        this.stockService = stockService;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        stockService.deduct(context.getSkuId(), context.getQuantity());
        context.setStockDeducted(true);
        context.markExecuted("stock");
        log.info("库存已扣减 orderNo={} sku={} qty={}",
                context.getOrderNo(), context.getSkuId(), context.getQuantity());
    }

    @Override
    public void rollback() {
        OrderContext context = getContextBean(OrderContext.class);
        if (!context.isStockDeducted()) {
            return;
        }
        if (context.isPaid()) {
            // 支付节点之后的节点再失败也不能走到"还库存"：钱已经收了，货必须留着。
            // 这是补偿的第二道闸——第一道是旁路节点（notify/audit）自己吞异常。
            log.error("支付已完成，禁止回滚库存 orderNo={} sku={} qty={}——需人工退款而不是放货",
                    context.getOrderNo(), context.getSkuId(), context.getQuantity());
            return;
        }
        stockService.restore(context.getSkuId(), context.getQuantity());
        context.setStockDeducted(false);
        log.warn("链路失败，库存已回滚 orderNo={} sku={} qty={}",
                context.getOrderNo(), context.getSkuId(), context.getQuantity());
    }
}
