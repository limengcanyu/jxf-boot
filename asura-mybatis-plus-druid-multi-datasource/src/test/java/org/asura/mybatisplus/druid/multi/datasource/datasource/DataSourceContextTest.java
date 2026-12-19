package org.asura.mybatisplus.druid.multi.datasource.datasource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 纯单元测试：当前库是线程变量，进出必须成对。
 */
class DataSourceContextTest {

    @AfterEach
    void tearDown() {
        DataSourceContext.clear();
    }

    @Test
    void currentIsNullBeforeAnyPush() {
        assertThat(DataSourceContext.current()).isNull();
    }

    @Test
    void nestedPushFallsBackToOuterDatabaseAfterPoll() {
        DataSourceContext.push(Database.USER);
        DataSourceContext.push(Database.ORDER);

        assertThat(DataSourceContext.current()).isEqualTo(Database.ORDER);

        DataSourceContext.poll();
        assertThat(DataSourceContext.current()).isEqualTo(Database.USER);

        DataSourceContext.poll();
        assertThat(DataSourceContext.current()).isNull();
    }

    @Test
    void pollOnEmptyStackIsNoOp() {
        DataSourceContext.poll();

        assertThat(DataSourceContext.current()).isNull();
    }

    @Test
    void callWithRestoresPreviousDatabase() {
        DataSourceContext.push(Database.USER);

        Database seen = DataSourceContext.callWith(Database.COMPANY, DataSourceContext::current);

        assertThat(seen).isEqualTo(Database.COMPANY);
        assertThat(DataSourceContext.current()).isEqualTo(Database.USER);
    }

    @Test
    void callWithRestoresPreviousDatabaseEvenWhenActionThrows() {
        DataSourceContext.push(Database.USER);

        assertThatThrownBy(() -> DataSourceContext.runWith(Database.ORDER, () -> {
            throw new IllegalStateException("业务失败");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(DataSourceContext.current()).isEqualTo(Database.USER);
    }
}
