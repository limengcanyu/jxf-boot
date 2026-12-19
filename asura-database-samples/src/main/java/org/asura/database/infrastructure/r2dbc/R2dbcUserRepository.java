package org.asura.database.infrastructure.r2dbc;

import io.r2dbc.spi.Row;

import org.asura.database.domain.User;
import org.asura.database.domain.repository.ReactiveUserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * R2DBC 实现：全程非阻塞，返回 {@code Mono/Flux}。
 *
 * <p>取值一律按列序号（{@code row.get(0, Long.class)}）：R2DBC 驱动返回的列名大小写由数据库决定，
 * H2 给的是大写，按名字取要写 {@code "ID"}，按序号取则与方言无关。
 */
@Repository
@Profile("r2dbc")
public class R2dbcUserRepository implements ReactiveUserRepository {

    private static final String COLUMNS = "id, name, age, email";

    private final DatabaseClient client;

    public R2dbcUserRepository(DatabaseClient client) {
        this.client = client;
    }

    @Override
    public Flux<User> findAll() {
        return client.sql("SELECT " + COLUMNS + " FROM sys_user ORDER BY id")
                .map(R2dbcUserRepository::mapRow)
                .all();
    }

    @Override
    public Mono<User> findById(Long id) {
        return client.sql("SELECT " + COLUMNS + " FROM sys_user WHERE id = :id")
                .bind("id", id)
                .map(R2dbcUserRepository::mapRow)
                .one();
    }

    @Override
    public Mono<User> findByEmail(String email) {
        return client.sql("SELECT " + COLUMNS + " FROM sys_user WHERE email = :email")
                .bind("email", email)
                .map(R2dbcUserRepository::mapRow)
                .one();
    }

    @Override
    public Mono<Long> insert(User user) {
        return client.sql("INSERT INTO sys_user (" + COLUMNS + ") VALUES (:id, :name, :age, :email)")
                .bind("id", user.id())
                .bind("name", user.name())
                .bind("age", user.age())
                .bind("email", user.email())
                .fetch()
                .rowsUpdated();
    }

    @Override
    public Mono<Long> update(User user) {
        return client.sql("UPDATE sys_user SET name = :name, age = :age, email = :email WHERE id = :id")
                .bind("name", user.name())
                .bind("age", user.age())
                .bind("email", user.email())
                .bind("id", user.id())
                .fetch()
                .rowsUpdated();
    }

    @Override
    public Mono<Long> deleteById(Long id) {
        return client.sql("DELETE FROM sys_user WHERE id = :id")
                .bind("id", id)
                .fetch()
                .rowsUpdated();
    }

    @Override
    public Mono<Long> count() {
        return client.sql("SELECT COUNT(*) FROM sys_user")
                .map((row, metadata) -> row.get(0, Long.class))
                .one();
    }

    private static User mapRow(Row row, io.r2dbc.spi.RowMetadata metadata) {
        return new User(row.get(0, Long.class), row.get(1, String.class), row.get(2, Integer.class),
                row.get(3, String.class));
    }
}
