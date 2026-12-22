package org.asura.mybatisplus.druid.multi.datasource.datasource;

import java.util.List;

/**
 * 固定的三个库。枚举本身是数据源 key，配置前缀用 {@link #key()}。
 */
public enum Database {

    USER("user", "用户库", List.of("t_user")),

    COMPANY("company", "公司库", List.of("t_company")),

    /** 子表在前：reset 时按顺序 DROP，将来加外键也不会被引用顺序卡住。 */
    ORDER("order", "订单库", List.of("t_order_item", "t_order"));

    private final String key;

    private final String label;

    private final List<String> tables;

    Database(String key, String label, List<String> tables) {
        this.key = key;
        this.label = label;
        this.tables = List.copyOf(tables);
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    /** 这个库里由本模块管理的表，reset 时按此顺序 DROP。 */
    public List<String> tables() {
        return tables;
    }
}
