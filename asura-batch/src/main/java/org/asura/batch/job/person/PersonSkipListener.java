package org.asura.batch.job.person;

import org.asura.batch.domain.Person;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;

/**
 * 记录被跳过的行。
 *
 * <p>只打日志、不吞异常：跳过策略已经决定"这一行不要了"，监听器的职责是留下证据，
 * 让运维能查到"哪一行被丢、为什么"。计数由 StepExecution 的 skipCount 提供，这里不重复维护。
 */
public class PersonSkipListener implements SkipListener<Person, Person> {

    private static final Logger log = LoggerFactory.getLogger(PersonSkipListener.class);

    @Override
    public void onSkipInRead(Throwable throwable) {
        log.warn("读取阶段跳过一行：{}", throwable.getMessage());
    }

    @Override
    public void onSkipInProcess(Person person, Throwable throwable) {
        log.warn("处理阶段跳过 {}：{}", person, throwable.getMessage());
    }

    @Override
    public void onSkipInWrite(Person person, Throwable throwable) {
        log.warn("写入阶段跳过 {}：{}", person, throwable.getMessage());
    }
}
