package org.asura.netty.dto;

/**
 * 示例用的业务消息。
 *
 * <p>原来是 {@code Map<String,Object>}：字段名散在三个 handler 里、"张三"这个路由键也是硬编码的
 * 字符串魔法值，拼错一个字母就静默不路由。换成 record 之后字段有名字，路由键也能被测试引用。
 *
 * @param name    客户端名字，服务端按它决定哪个 handler 处理
 * @param age     年龄
 * @param address 服务端回填的地址，客户端发来的消息里没有
 */
public record UserMessage(String name, Integer age, String address) {

    public UserMessage(String name, Integer age) {
        this(name, age, null);
    }

    public UserMessage withAddress(String newAddress) {
        return new UserMessage(name, age, newAddress);
    }
}