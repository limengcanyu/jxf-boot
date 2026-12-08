package org.asura.liteflow.flow;

import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeComponent;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.domain.StockItem;
import org.asura.liteflow.service.StockService;
import org.asura.liteflow.service.exception.InvalidOrderException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 校验节点。只做"能不能下单"的判断，价格、库存数值都交给服务算。
 */
@LiteflowComponent(id = "validate", name = "参数校验")
public class ValidateComponent extends NodeComponent {

    private static final Logger log = LoggerFactory.getLogger(ValidateComponent.class);

    private final StockService stockService;

    public ValidateComponent(StockService stockService) {
        this.stockService = stockService;
    }

    @Override
    public void process() {
        OrderContext context = getContextBean(OrderContext.class);
        if (context.getQuantity() <= 0) {
            throw new InvalidOrderException("购买数量必须大于 0");
        }
        if (context.getQuantity() > 99) {
            throw new InvalidOrderException("单笔最多购买 99 件");
        }
        StockItem item = stockService.requireStock(context.getSkuId());
        context.setSkuName(item.name());
        context.markExecuted("validate");
        log.info("校验通过 orderNo={} sku={}", context.getOrderNo(), context.getSkuId());
    }
}