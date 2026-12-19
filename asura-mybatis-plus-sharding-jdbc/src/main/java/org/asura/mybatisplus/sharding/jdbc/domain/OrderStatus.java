package org.asura.mybatisplus.sharding.jdbc.domain;

public enum OrderStatus {

    CREATED,

    PAID,

    CANCELLED;

    public boolean isFinal() {
        return this == CANCELLED;
    }
}
