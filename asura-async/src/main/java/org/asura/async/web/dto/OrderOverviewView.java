package org.asura.async.web.dto;

import org.asura.async.domain.OrderOverview;

/**
 * 订单概览视图：三个下游的数据 + 实际耗时 + 工作线程信息（便于排查"到底是不是异步跑的"）。
 */
public record OrderOverviewView(
        String orderNo,
        CustomerView customer,
        StockView stock,
        ShippingView shipping,
        long costMillis) {

    public record CustomerView(String customerId, String name, String tenant, String workerThread) {
    }

    public record StockView(String skuId, int available, String tenant, String workerThread) {
    }

    public record ShippingView(String status, boolean degraded, String tenant, String workerThread) {
    }

    public static OrderOverviewView from(OrderOverview overview) {
        return new OrderOverviewView(
                overview.orderNo(),
                new CustomerView(overview.customer().customerId(), overview.customer().name(),
                        overview.customer().tenantSeen(), overview.customer().workerThread()),
                new StockView(overview.stock().skuId(), overview.stock().available(),
                        overview.stock().tenantSeen(), overview.stock().workerThread()),
                new ShippingView(overview.shipping().status(), overview.shipping().degraded(),
                        overview.shipping().tenantSeen(), overview.shipping().workerThread()),
                overview.costMillis());
    }
}
