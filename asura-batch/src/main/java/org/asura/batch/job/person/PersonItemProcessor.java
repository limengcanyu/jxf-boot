package org.asura.batch.job.person;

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
        Person upperCased = new Person(
                person.firstName().toUpperCase(),
                person.lastName().toUpperCase(),
                person.age());
        log.debug("转换 {} -> {}", person, upperCased);
        return upperCased;
    }
}
