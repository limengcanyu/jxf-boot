package org.asura.mybatis.plus.infrastructure;

import com.baomidou.mybatisplus.core.exceptions.MybatisPlusException;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserMapper;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 直接针对 Mapper 的安全网测试。
 * <p>
 * 这些断言没有 HTTP 入口可走——{@code BlockAttackInnerInterceptor} 拦的是"没有 WHERE 的更新"，
 * 正常业务代码根本不该发出这种 SQL。所以这里直接调 Mapper 证明插件真的生效：
 * 删掉配置里的那一行，这条用例立刻红。
 * <p>
 * 库是 Testcontainers 起的真实 MySQL：{@code @TableLogic} 生成 {@code deleted = 0}、
 * 乐观锁拼 {@code version = ?} 都是方言相关的 SQL，H2 上绿不代表 MySQL 上绿。
 */
@SpringBootTest
class MapperGuardIT extends AbstractMySQLIntegrationTest {

    @Autowired
    UserMapper userMapper;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcClient jdbcClient;

    @Test
    void updateWithoutWhereIsBlocked() {
        UserEntity entity = new UserEntity();
        entity.setAge(99);

        // Mapper 抛出的异常会被 mybatis-spring 包成 MyBatisSystemException，真正的原因在 rootCause
        assertThatThrownBy(() -> userMapper.update(entity, Wrappers.<UserEntity>update()))
                .hasRootCauseInstanceOf(MybatisPlusException.class)
                .hasRootCauseMessage("Prohibition of table update operation");
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM t_user WHERE age = 99").query(Long.class).single()).isZero();
    }

    @Test
    void logicalDeleteHidesRowButKeepsIt() {
        User user = userRepository.save(User.register("tombstone", 30, "tombstone@example.com"));

        assertThat(userRepository.deleteById(user.id())).isTrue();

        assertThat(userRepository.findById(user.id())).isEmpty();
        assertThat(jdbcClient.sql("SELECT deleted FROM t_user WHERE id = :id")
                .param("id", user.id()).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void versionStartsAtZeroAndGrowsOnUpdate() {
        User created = userRepository.save(User.register("versioned", 30, "versioned@example.com"));
        assertThat(created.version()).isZero();

        created.changeProfile(31, "versioned2@example.com");
        User updated = userRepository.save(created);

        assertThat(updated.version()).isEqualTo(1);
    }
}
