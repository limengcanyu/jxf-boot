package org.asura.batch.job.person;

import org.asura.batch.domain.Person;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * processor 只做大小写归一，年龄透传。写一条就够，但必须断言"年龄没被顺手改掉"——
 * 新建对象时漏一个字段是这里最容易犯的错。
 */
class PersonItemProcessorTest {

    private final PersonItemProcessor processor = new PersonItemProcessor();

    @Test
    void upperCasesNamesAndKeepsAge() {
        Person processed = processor.process(new Person("Jill", "Doe", 24));

        assertThat(processed).isEqualTo(new Person("JILL", "DOE", 24));
    }

    @Test
    void returnsNewInstanceSoReaderStateIsUntouched() {
        Person source = new Person("jill", "doe", 24);

        Person processed = processor.process(source);

        assertThat(processed).isNotSameAs(source);
        assertThat(source.firstName()).isEqualTo("jill");
    }
}
