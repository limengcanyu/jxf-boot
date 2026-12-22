package org.asura.database.infrastructure.r2dbc;

import java.util.List;
import java.util.function.BiFunction;

import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;

import org.asura.database.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.FetchSpec;
import org.springframework.r2dbc.core.RowsFetchSpec;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 响应式仓储：绑定参数、行映射（按列序号取值，与库的列名大小写无关）、rowsUpdated 透传。
 */
class R2dbcUserRepositoryTest {

    private DatabaseClient client;

    private DatabaseClient.GenericExecuteSpec spec;

    private RowsFetchSpec<User> userRows;

    private FetchSpec<java.util.Map<String, Object>> fetchSpec;

    private RowsFetchSpec<Long> countRows;

    private R2dbcUserRepository repository;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        client = mock(DatabaseClient.class);
        spec = mock(DatabaseClient.GenericExecuteSpec.class);
        userRows = mock(RowsFetchSpec.class);
        fetchSpec = mock(FetchSpec.class);
        when(client.sql(anyString())).thenReturn(spec);
        when(spec.bind(anyString(), any())).thenReturn(spec);
        countRows = mock(RowsFetchSpec.class);
        when(spec.map(any(BiFunction.class))).thenReturn(userRows);
        when(spec.fetch()).thenReturn(fetchSpec);
        repository = new R2dbcUserRepository(client);
    }

    @Test
    void findAllReturnsEveryRow() {
        when(userRows.all()).thenReturn(Flux.just(user(1L), user(2L)));

        StepVerifier.create(repository.findAll().map(User::id)).expectNext(1L, 2L).verifyComplete();
        verify(client).sql("SELECT id, name, age, email FROM sys_user ORDER BY id");
    }

    @Test
    void findByIdAndEmailBindNamedParameters() {
        when(userRows.one()).thenReturn(Mono.just(user(1L)));

        StepVerifier.create(repository.findById(1L)).expectNext(user(1L)).verifyComplete();
        StepVerifier.create(repository.findByEmail("u1@example.com")).expectNext(user(1L)).verifyComplete();
        verify(spec).bind("id", 1L);
        verify(spec).bind("email", "u1@example.com");
    }

    @Test
    void missingRowEmitsEmptyMono() {
        when(userRows.one()).thenReturn(Mono.empty());

        StepVerifier.create(repository.findById(9L)).verifyComplete();
    }

    @Test
    void writesForwardRowsUpdated() {
        when(fetchSpec.rowsUpdated()).thenReturn(Mono.just(1L));

        StepVerifier.create(repository.insert(user(1L))).expectNext(1L).verifyComplete();
        StepVerifier.create(repository.update(user(1L))).expectNext(1L).verifyComplete();
        StepVerifier.create(repository.deleteById(1L)).expectNext(1L).verifyComplete();
    }

    @Test
    @SuppressWarnings("unchecked")
    void countReadsFirstColumnAsLong() {
        when(spec.map(any(BiFunction.class))).thenReturn((RowsFetchSpec) countRows);
        when(countRows.one()).thenReturn(Mono.just(3L));

        StepVerifier.create(repository.count()).expectNext(3L).verifyComplete();
        verify(client).sql("SELECT COUNT(*) FROM sys_user");

        // one() 被 mock 掉后映射 lambda 本身不会执行，这里单独喂一行真实 Row 进去：
        // COUNT(*) 的列类型是 Long，按序号取第 0 列，与别的实现（JDBC 的 getLong）口径一致。
        ArgumentCaptor<BiFunction<Row, RowMetadata, Long>> captor = ArgumentCaptor.forClass(BiFunction.class);
        verify(spec).map(captor.capture());
        Row row = mock(Row.class);
        when(row.get(0, Long.class)).thenReturn(3L);

        assertThat(captor.getValue().apply(row, mock(RowMetadata.class))).isEqualTo(3L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void rowMapperReadsByIndex() {
        repository.findAll();

        ArgumentCaptor<BiFunction<Row, RowMetadata, User>> captor = ArgumentCaptor.forClass(BiFunction.class);
        verify(spec).map(captor.capture());

        Row row = mock(Row.class);
        when(row.get(0, Long.class)).thenReturn(7L);
        when(row.get(1, String.class)).thenReturn("张三");
        when(row.get(2, Integer.class)).thenReturn(30);
        when(row.get(3, String.class)).thenReturn("u7@example.com");

        assertThat(captor.getValue().apply(row, mock(RowMetadata.class))).isEqualTo(user(7L));
    }

    private static User user(Long id) {
        return new User(id, "张三", 30, "u" + id + "@example.com");
    }
}
