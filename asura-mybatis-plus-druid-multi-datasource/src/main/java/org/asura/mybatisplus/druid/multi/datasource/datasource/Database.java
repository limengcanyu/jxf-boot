package org.asura.mybatisplus.druid.multi.datasource.datasource;

/**
 * 固定的三个库。枚举本身是数据源 key，配置前缀用 {@link #key()}。
 */
public enum Database {

    USER("user", "用户库"),

    COMPANY("company", "公司库"),

    ORDER("order", "订单库");

    private final String key;

    private final String label;

    Database(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }
}
