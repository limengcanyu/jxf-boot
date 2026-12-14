package org.asura.batch.job.person;

import org.asura.batch.domain.Person;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 跳过监听器：三个回调都不能吞异常、也不能抛。
 *
 * <p>读阶段的跳过由 `skipsBadRowAndKeepsGoing` 真跑出来；处理/写两个阶段在示例数据里
 * 永远不会触发，但它们同样是"生产里出问题时的唯一线索"，所以直接调一遍钉住行为：
 * 监听器自己抛异常会把整条 skip 链路变成 job 失败。</p>
 */
class PersonSkipListenerTest {

    private final PersonSkipListener listener = new PersonSkipListener();

    @Test
    @DisplayName("处理/写入阶段跳过只打日志，不抛异常")
    void skipCallbacksDoNotThrow() {
        Person person = new Person("JILL", "DOE", 24);
        IllegalStateException failure = new IllegalStateException("库挂了");

        assertThatCode(() -> listener.onSkipInProcess(person, failure)).doesNotThrowAnyException();
        assertThatCode(() -> listener.onSkipInWrite(person, failure)).doesNotThrowAnyException();
        assertThatCode(() -> listener.onSkipInRead(failure)).doesNotThrowAnyException();
    }
}
