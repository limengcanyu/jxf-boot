package org.asura.mybatis.plus.infrastructure.persistence;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.asura.mybatis.plus.exception.ConflictException;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserMapper;
import org.asura.mybatis.plus.infrastructure.persistence.mapper.UserSummaryRow;
import org.asura.mybatis.plus.service.dto.PageResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 仓储实现的行为契约。
 * <p>
 * 全是 mock Mapper 的纯单测：这里要钉住的是"服务层依赖的语义"——唯一键冲突翻译成 409、
 * 版本条件落空翻译成 409、分页参数被夹到安全区间——而不是 SQL 长什么样。
 * SQL 对不对由 {@code UserCrudIT} 在真实 MySQL 上验证。
 */
class UserRepositoryImplTest {

    private final UserMapper userMapper = mock(UserMapper.class);

    private final UserRepositoryImpl repository = new UserRepositoryImpl(userMapper);

    @Test
    void insertAssignsIdAndReadsBackFilledTimestamps() {
        when(userMapper.insert(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity entity = invocation.getArgument(0);
            entity.setId(5L);
            entity.setCreatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
            entity.setUpdatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
            return 1;
        });
        when(userMapper.selectById(5L)).thenAnswer(invocation -> {
            UserEntity entity = new UserEntity();
            entity.setId(5L);
            entity.setUsername("alice");
            entity.setAge(28);
            entity.setEmail("alice@example.com");
            entity.setStatus("ACTIVE");
            entity.setVersion(0L);
            return entity;
        });

        User saved = repository.save(User.register("alice", 28, "alice@example.com"));

        assertThat(saved.id()).isEqualTo(5L);
        assertThat(saved.version()).isZero();
    }

    @Test
    void duplicateUsernameBecomesConflict() {
        when(userMapper.insert(any(UserEntity.class))).thenThrow(new DuplicateKeyException("uk_user_username"));

        assertThatThrownBy(() -> repository.save(User.register("alice", 28, "alice@example.com")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("alice");
    }

    @Test
    void updateCopiesFieldsOntoTheLoadedEntity() {
        UserEntity existing = entity(1L, "alice", 28, 3L);
        when(userMapper.selectById(1L)).thenReturn(existing);
        when(userMapper.updateById(existing)).thenReturn(1);

        User user = User.reconstruct(1L, "alice", 30, "alice2@example.com", UserStatus.ACTIVE, 3L,
                LocalDateTime.of(2024, 1, 1, 0, 0), LocalDateTime.of(2024, 1, 1, 0, 0));

        User updated = repository.save(user);

        // 必须是"先读回再改"：直接 new 一个只带主键的实体，@Version 条件会失效
        assertThat(existing.getAge()).isEqualTo(30);
        assertThat(existing.getEmail()).isEqualTo("alice2@example.com");
        assertThat(existing.getVersion()).isEqualTo(3L);
        verify(userMapper).updateById(existing);
        // 更新后要返回回读结果，返回 null 会让上层 NPE（或把"改成功了"当成没改成）
        assertThat(updated).isNotNull();
        assertThat(updated.id()).isEqualTo(1L);
        assertThat(updated.email()).isEqualTo("alice2@example.com");
    }

    @Test
    void updateOfDeletedRowBecomesConflict() {
        when(userMapper.selectById(1L)).thenReturn(null);

        assertThatThrownBy(() -> repository.save(user(1L)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("并发删除");
        verify(userMapper, never()).updateById(any(UserEntity.class));
    }

    @Test
    void optimisticLockFailureBecomesConflict() {
        UserEntity existing = entity(1L, "alice", 28, 3L);
        when(userMapper.selectById(1L)).thenReturn(existing);
        when(userMapper.updateById(existing)).thenReturn(0);

        assertThatThrownBy(() -> repository.save(user(1L)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("并发修改");
    }

    @Test
    void findByIdReturnsEmptyWhenMissing() {
        when(userMapper.selectById(404L)).thenReturn(null);

        assertThat(repository.findById(404L)).isEmpty();
    }

    @Test
    void findByUsernameTakesFirstMatch() {
        when(userMapper.selectList(any())).thenReturn(List.of(entity(2L, "alice", 28, 0L)));

        assertThat(repository.findByUsername("alice")).get()
                .extracting(User::id)
                .isEqualTo(2L);

        when(userMapper.selectList(any())).thenReturn(List.of());
        assertThat(repository.findByUsername("nobody")).isEmpty();
    }

    @Test
    void searchClampsPageAndSize() {
        when(userMapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<UserEntity> request = invocation.getArgument(0);
            request.setRecords(List.of(entity(1L, "alice", 28, 0L)));
            request.setTotal(1);
            return request;
        });

        PageResult<User> result = repository.search("a", UserStatus.ACTIVE, 0, 999);

        ArgumentCaptor<Page<UserEntity>> captor = pageCaptor();
        verify(userMapper).selectPage(captor.capture(), any());
        assertThat(captor.getValue().getCurrent()).isEqualTo(1);
        assertThat(captor.getValue().getSize()).isEqualTo(200);
        assertThat(result.items()).hasSize(1);
        assertThat(result.total()).isEqualTo(1);
        assertThat(result.page()).isEqualTo(1);
    }

    @Test
    void searchAcceptsMissingFilters() {
        when(userMapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<UserEntity> request = invocation.getArgument(0);
            request.setRecords(List.of());
            return request;
        });

        assertThat(repository.search(null, null, 1, 20).items()).isEmpty();
    }

    @Test
    void searchIgnoresWhitespaceOnlyKeyword() {
        when(userMapper.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            Page<UserEntity> request = invocation.getArgument(0);
            request.setRecords(List.of());
            return request;
        });

        repository.search("   ", null, 1, 20);

        // 只判 null 不判空白的话，这里会拼出 LIKE '%   %'——查不到数据还白扫一遍全表
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<UserEntity>> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(userMapper).selectPage(any(Page.class), captor.capture());
        assertThat(captor.getValue().getSqlSegment()).doesNotContain("username");
    }

    @Test
    void likeWildcardsInKeywordAreEscaped() {
        // 不转义时 LIKE '%100%_off%' 里的 % 和 _ 是通配符：搜"100%"会退化成匹配全表
        assertThat(UserRepositoryImpl.escapeLike("100%_off")).isEqualTo("100\\%\\_off");
        // 反斜杠必须先转义，否则 keyword 里的 \% 会被当成"已转义的百分号"反而拼坏
        assertThat(UserRepositoryImpl.escapeLike("c:\\temp")).isEqualTo("c:\\\\temp");
    }

    @Test
    void updateThatVanishesBetweenTwoReadsBecomesConflict() {
        UserEntity existing = entity(1L, "alice", 28, 3L);
        // 第一次读回拿到旧行，更新成功，再回读时已被物理删除
        when(userMapper.selectById(1L)).thenReturn(existing, (UserEntity) null);
        when(userMapper.updateById(existing)).thenReturn(1);

        assertThatThrownBy(() -> repository.save(user(1L)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("并发删除");
    }

    @Test
    void insertWithoutReadBackFailsLoudly() {
        when(userMapper.insert(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity entity = invocation.getArgument(0);
            entity.setId(7L);
            return 1;
        });
        when(userMapper.selectById(7L)).thenReturn(null);

        // 插入成功却读不回来是"库和映射对不上"的硬故障，不能悄悄返回空对象
        assertThatThrownBy(() -> repository.save(User.register("alice", 28, "alice@example.com")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("7");
    }

    @Test
    void deleteByIdReportsWhetherAnyRowWasTouched() {
        when(userMapper.deleteById(1L)).thenReturn(1);
        when(userMapper.deleteById(2L)).thenReturn(0);

        assertThat(repository.deleteById(1L)).isTrue();
        assertThat(repository.deleteById(2L)).isFalse();
    }

    @Test
    void searchSummariesMapsJoinRows() {
        when(userMapper.selectSummaryPage(any(Page.class), eq("ali"))).thenAnswer(invocation -> {
            Page<UserSummaryRow> request = invocation.getArgument(0);
            request.setRecords(List.of(summaryRow(1L, "alice", 28, 2L)));
            request.setTotal(1);
            return request;
        });

        PageResult<UserRepository.UserSummary> result = repository.searchSummaries("ali", 1, 10);

        assertThat(result.items()).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(1L);
            assertThat(summary.username()).isEqualTo("alice");
            // age 也要过一遍：join 投影行少读一列，前端列表上年龄就整列是 0
            assertThat(summary.age()).isEqualTo(28);
            assertThat(summary.addressCount()).isEqualTo(2L);
        });
        assertThat(result.total()).isEqualTo(1);
    }

    @Test
    void searchSummariesEscapesLikeWildcardsLikeSearchDoes() {
        when(userMapper.selectSummaryPage(any(Page.class), any())).thenAnswer(invocation -> invocation.getArgument(0));

        repository.searchSummaries("100%", 1, 10);

        // 与 search 同一套语义：关键词里的 % 必须被当成字面量，
        // 否则同一个输入两个接口给出不同的 total
        verify(userMapper).selectSummaryPage(any(Page.class), eq("100\\%"));
    }

    @Test
    void searchSummariesSendsNullWhenKeywordIsBlank() {
        when(userMapper.selectSummaryPage(any(Page.class), any())).thenAnswer(invocation -> invocation.getArgument(0));

        repository.searchSummaries("   ", 1, 10);
        repository.searchSummaries(null, 1, 10);

        // 空白与 null 都必须落成"不带条件"，两次调用各一次
        verify(userMapper, times(2)).selectSummaryPage(any(Page.class), eq(null));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ArgumentCaptor<Page<UserEntity>> pageCaptor() {
        return (ArgumentCaptor) ArgumentCaptor.forClass(Page.class);
    }

    private static User user(Long id) {
        return User.reconstruct(id, "alice", 30, "alice2@example.com", UserStatus.ACTIVE, 3L,
                LocalDateTime.of(2024, 1, 1, 0, 0), LocalDateTime.of(2024, 1, 1, 0, 0));
    }

    private static UserEntity entity(Long id, String username, int age, long version) {
        UserEntity entity = new UserEntity();
        entity.setId(id);
        entity.setUsername(username);
        entity.setAge(age);
        entity.setEmail(username + "@example.com");
        entity.setStatus("ACTIVE");
        entity.setVersion(version);
        entity.setDeleted(0);
        return entity;
    }

    private static UserSummaryRow summaryRow(Long id, String username, int age, long count) {
        UserSummaryRow row = new UserSummaryRow();
        row.setId(id);
        row.setUsername(username);
        row.setAge(age);
        row.setAddressCount(count);
        return row;
    }
}