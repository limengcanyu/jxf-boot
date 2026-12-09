package org.asura.rocketmq.support.exception;

/** 查询的运单还没有任何轨迹。 */
public class ParcelNotFoundException extends RuntimeException {

    public ParcelNotFoundException(String waybillNo) {
        super("运单不存在: " + waybillNo);
    }
}
