package org.asura.database.support;

import java.util.concurrent.atomic.AtomicLong;

import org.springframework.stereotype.Component;

/**
 * 主键生成器。
 *
 * <p>四套实现共用它，是为了让"四种写法的差异只在数据访问方式上"：主键若交给数据库自增，
 * JdbcClient / JPA / jOOQ / R2DBC 各自取回生成键的写法都不一样，示例就变成了四份"怎么取回主键"。
 * 真实项目里这一步会换成数据库自增、雪花或号段，四种实现的差异同样存在——这正是要单独讲的地方。
 */
@Component
public class IdGenerator {

    private final AtomicLong sequence = new AtomicLong(1000);

    public long next() {
        return sequence.incrementAndGet();
    }
}
