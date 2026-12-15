package org.asura.caffeine.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.caffeine.dto.UserDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 模拟仓储：查不到必须返回 null。
 *
 * <p>这条约定是整条缓存链路的起点——仓储要是"查不到就造一个人"，`unless = "#result == null"`
 * 就永远不生效，接口的 404 分支也走不到。所以"未知 id 返回 null"要单独断言。
 */
class UserRepositoryTest {

    private final UserRepository repository = new UserRepository();

    @Test
    @DisplayName("内置两个用户，未知 id 返回 null 而不是凭空造一个")
    void findByIdReturnsNullForUnknown() {
        assertThat(repository.findById(1L).getUserName()).isEqualTo("张三");
        assertThat(repository.findById(2L).getUserName()).isEqualTo("李四");
        assertThat(repository.findById(9999L)).isNull();
    }

    @Test
    @DisplayName("save 之后能查到，delete 之后又查不到")
    void saveAndDelete() {
        UserDTO created = new UserDTO(9L, "新用户", 30, "13500135000");

        assertThat(repository.save(created)).isSameAs(created);
        assertThat(repository.findById(9L).getUserName()).isEqualTo("新用户");

        repository.delete(9L);
        assertThat(repository.findById(9L)).isNull();
    }

    @Test
    @DisplayName("回源计数：每次 findById 都加一，reset 归零")
    void countsLoads() {
        repository.resetLoadCount();
        assertThat(repository.loadCount()).isZero();

        repository.findById(1L);
        repository.findById(2L);
        repository.findById(9999L);

        assertThat(repository.loadCount()).isEqualTo(3);

        repository.resetLoadCount();
        assertThat(repository.loadCount()).isZero();
    }
}