package org.asura.batch.job.person;

import java.util.Locale;

import org.asura.batch.domain.Person;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.infrastructure.item.ItemProcessor;

/**
 * 把姓名统一成大写。
 *
 * <p>processor 保持无状态：有状态的话重启时无法从上次的位置继续，Spring Batch 的 restart 会失真。
 * 这里唯一的副作用是日志。
 */
public class PersonItemProcessor implements ItemProcessor<Person, Person> {

    private static final Logger log = LoggerFactory.getLogger(PersonItemProcessor.class);

    @Override
    public Person process(Person person) {
        // 必须带 Locale.ROOT：无参 toUpperCase() 跟随默认语言环境，
        // 在土耳其语下 'i' 会变成 'İ'，同一个 CSV 在不同机器上导入出不同的名字。
        Person upperCased = new Person(
                person.firstName().toUpperCase(Locale.ROOT),
                person.lastName().toUpperCase(Locale.ROOT),
                person.age());
        log.debug("转换 {} -> {}", person, upperCased);
        return upperCased;
    }
}
