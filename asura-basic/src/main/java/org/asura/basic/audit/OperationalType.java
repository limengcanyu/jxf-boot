package org.asura.basic.audit;

/**
 * 操作类型。
 *
 * <p>原来是 {@code OperationalTypeConst} 里两对常量（int + 中文串）加一个 switch 方法：
 * 加一种类型要改三处；{@code getOperationalTypeName(9)} 返回空串——注解里写错数字既不报错，
 * 日志里也只是少一段类型名。改成枚举后编译期就挡住，中文名跟着常量走。
 */
public enum OperationalType {

    ADD("新增"),
    UPDATE("更新"),
    DELETE("删除");

    private final String label;

    OperationalType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}