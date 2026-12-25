package org.asura.restful.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.asura.restful.dto.request.UserCreateRequest;
import org.asura.restful.dto.request.UserUpdateRequest;
import org.asura.restful.dto.response.UserResponse;
import org.asura.restful.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

/**
 * 用户服务的纯单元测试：不起 Spring，直接 {@code new} 一个实例。
 *
 * <p>重点在两个"只在更新路径才出现"的分支：改用户名/邮箱时的唯一性复查（排除自己），
 * 以及排序列的四个白名单分支——接口层只走默认的"按创建时间倒序"，其余三列从没被执行过。
 */
class UserServiceImplTest {

    private UserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UserServiceImpl();
    }

    private UserResponse create(String username, String email) {
        return service.createUser(UserCreateRequest.builder()
                .username(username)
                .email(email)
                .phone("13800138000")
                .password("password123")
                .build());
    }

    @Test
    @DisplayName("更新用户名成功，且新用户名参与后续唯一性判断")
    void updateUsername() {
        UserResponse created = create("alice", "alice@example.com");

        UserResponse updated = service.updateUser(created.id(),
                UserUpdateRequest.builder().username("alice2").build());

        assertThat(updated.username()).isEqualTo("alice2");
    }

    @Test
    @DisplayName("把用户名改成别人已占用的值会被拒，改成自己原来的值不会")
    void updateUsernameUniqueness() {
        create("bob", "bob@example.com");
        UserResponse created = create("carol", "carol@example.com");

        assertThatThrownBy(() -> service.updateUser(created.id(),
                UserUpdateRequest.builder().username("bob").build()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("用户名已存在");

        // 传回自己原来的用户名：existsByUsername 里的 excludeId 必须排除自己，否则这里会误报
        assertThat(service.updateUser(created.id(),
                UserUpdateRequest.builder().username("carol").build()).username())
                .isEqualTo("carol");
    }

    @Test
    @DisplayName("改邮箱同理：占用别人的被拒，重复提交自己的不报错")
    void updateEmailUniqueness() {
        create("dave", "dave@example.com");
        UserResponse created = create("erin", "erin@example.com");

        assertThatThrownBy(() -> service.updateUser(created.id(),
                UserUpdateRequest.builder().email("dave@example.com").build()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("邮箱已被注册");

        // 传回自己原来的邮箱：existsByEmail 里的 excludeId 必须排除自己，否则这里会误报
        assertThat(service.updateUser(created.id(),
                UserUpdateRequest.builder().email("erin@example.com").build()).email())
                .isEqualTo("erin@example.com");

        assertThat(service.updateUser(created.id(),
                UserUpdateRequest.builder().email("erin2@example.com").build()).email())
                .isEqualTo("erin2@example.com");
    }

    @Test
    @DisplayName("手机号、密码、昵称、状态都能单独更新")
    void updateScalarFields() {
        UserResponse created = create("frank", "frank@example.com");

        UserResponse updated = service.updateUser(created.id(), UserUpdateRequest.builder()
                .phone("13900139000")
                .password("newpassword")
                .nickname("新昵称")
                .status(0)
                .build());

        assertThat(updated.phone()).isEqualTo("13900139000");
        assertThat(updated.nickname()).isEqualTo("新昵称");
        assertThat(updated.status()).isZero();
        // 密码只进实体不进响应，改完仍不可见
        assertThat(updated.toString()).doesNotContain("newpassword");
        // 但存储里必须真的换成了新密码的哈希：setPassword 被漏掉时接口照样回 200，
        // 用户以为改成了新密码，实际还能用旧密码登录
        assertThat(storedPassword(created.id()))
                .isEqualTo(sha256Hex("newpassword"))
                .hasSize(64)
                .isNotEqualTo("password123");
        // updatedAt 也要跟着刷新，否则"最近修改时间"永远停在创建那一刻
        assertThat(storedUser(created.id()).getUpdatedAt()).isNotEqualTo(storedUser(created.id()).getCreatedAt());
    }

    @Test
    @DisplayName("更新不存在的用户返回 404 语义")
    void updateMissingUser() {
        assertThatThrownBy(() -> service.updateUser("nope", UserUpdateRequest.builder().nickname("x").build()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("用户不存在");
    }

    @Test
    @DisplayName("排序：四个白名单字段 × 两个方向都按预期工作")
    void sortsByWhitelistedFields() {
        create("zoe", "zoe@example.com");
        create("amy", "amy@example.com");

        assertThat(usernames("username", "asc")).containsExactly("amy", "zoe");
        assertThat(usernames("username", "desc")).containsExactly("zoe", "amy");
        assertThat(emails("email", "asc")).containsExactly("amy@example.com", "zoe@example.com");
        assertThat(usernames(null, "asc")).hasSize(2);          // 没传字段仍按创建时间
        assertThat(usernames("", "asc")).hasSize(2);            // ?sortBy= 空串同上
        // 未知字段不再静默回落：客户端以为排好了、实际拿的是创建时间序，只有翻页才发现
        assertThatThrownBy(() -> usernames("unknown", "desc"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的排序字段: unknown")
                .hasMessageContaining("username");
        assertThat(statuses("status", "asc")).containsExactly(1, 1);
        // sortDir 大小写不敏感
        assertThat(usernames("username", "ASC")).containsExactly("amy", "zoe");
    }

    @Test
    @DisplayName("密码永远不出现在响应里")
    void responseNeverLeaksPassword() {
        UserResponse created = create("grace", "grace@example.com");

        assertThat(created.toString()).doesNotContain("password123");
        assertThat(created.getClass().getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .doesNotContain("password");
        // 响应里没有，但存储里必须是 SHA-256 十六进制：返回空串的话账号建出来就有了空密码
        assertThat(storedPassword(created.id()))
                .isEqualTo(sha256Hex("password123"))
                .hasSize(64);
    }

    @Test
    @DisplayName("JDK 拿不到 SHA-256 时转成 500 业务异常，而不是把 NoSuchAlgorithmException 漏出去")
    void hashFailureBecomesInternalError() {
        try (MockedStatic<MessageDigest> digest = mockStatic(MessageDigest.class)) {
            digest.when(() -> MessageDigest.getInstance("SHA-256"))
                    .thenThrow(new NoSuchAlgorithmException("no sha-256"));

            BusinessException thrown = org.junit.jupiter.api.Assertions.assertThrows(BusinessException.class,
                    () -> create("heidi", "heidi@example.com"));
            assertThat(thrown).hasMessage("密码加密失败");
            assertThat(thrown.getCode()).isEqualTo(500);
        }
    }

    @Test
    @DisplayName("更新被拒时一个字段都不能改：邮箱撞车不该顺带把用户名改掉")
    void rejectedUpdateLeavesUserUntouched() {
        UserResponse alice = create("alice", "alice@example.com");
        create("bob", "bob@example.com");

        assertThatThrownBy(() -> service.updateUser(alice.id(), UserUpdateRequest.builder()
                .username("alice2")
                .email("bob@example.com")
                .build()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("邮箱已被注册");

        UserResponse after = service.getUserById(alice.id());
        assertThat(after.username()).isEqualTo("alice");
        assertThat(after.email()).isEqualTo("alice@example.com");
    }

    @Test
    @DisplayName("并发注册同一个用户名只有一个成功，其余都是「用户名已存在」")
    void concurrentCreateKeepsUsernameUnique() throws Exception {
        // 多轮 + 大并发：旧实现是锁外查重、锁外 put，两个请求可以同时查到"没人用"，
        // 于是同一个用户名被两次注册成功。单轮 16 线程窗口太窄打不中，
        // 这里 10 轮 × 64 线程，让线程在信号量放倒后尽量同时进入查重。
        int rounds = 10;
        int threads = 64;
        List<String> violations = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int round = 0; round < rounds; round++) {
                String username = "sameuser" + round;
                String email = "same" + round + "@example.com";
                CountDownLatch start = new CountDownLatch(1);
                CountDownLatch done = new CountDownLatch(threads);
                AtomicInteger success = new AtomicInteger();
                for (int i = 0; i < threads; i++) {
                    pool.execute(() -> {
                        try {
                            start.await();
                            service.createUser(UserCreateRequest.builder()
                                    .username(username)
                                    .email(email)
                                    .password("password123")
                                    .build());
                            success.incrementAndGet();
                        } catch (BusinessException ignored) {
                            // 预期：唯一性冲突
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                assertThat(done.await(20, TimeUnit.SECONDS)).isTrue();
                if (success.get() != 1) {
                    violations.add(username + " 成功 " + success.get() + " 次");
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(violations).as("同一个用户名被注册成功多次，说明查重与写入不是原子的").isEmpty();
    }

    @Test
    @DisplayName("并发改同一个用户的用户名，只有一个生效，响应与存储一致")
    void concurrentUpdateKeepsSingleWinner() throws Exception {
        UserResponse target = create("carol", "carol@example.com");
        int threads = 8;
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<UserResponse> accepted = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int i = 0; i < threads; i++) {
                String name = "carol" + i;
                pool.execute(() -> {
                    try {
                        start.await();
                        UserResponse r = service.updateUser(target.id(),
                                UserUpdateRequest.builder().username(name).build());
                        synchronized (accepted) {
                            accepted.add(r);
                        }
                    } catch (BusinessException ignored) {
                        // 后到的请求可能看到别人刚改的名字
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(accepted).isNotEmpty();
        String stored = service.getUserById(target.id()).username();
        assertThat(stored).isNotEqualTo("carol").startsWith("carol");
        // 每个 200 的响应都对应它当时写入的值，最终存储值必须是其中一个响应值
        assertThat(accepted).extracting(UserResponse::username).contains(stored);
    }

    @Test
    @DisplayName("两个不同用户并发改成同一个用户名：只能有一个成功，另一个必须被唯一性挡住")
    void concurrentUpdateAcrossUsersKeepsUsernameUnique() throws Exception {
        // 锁 user 只能串行化"同一个用户"的修改。两个不同用户同时改成同一个用户名时，
        // 各自持有自己的 user 锁，都能扫到"这个名字没人用"，然后各自写进去——唯一性形同虚设。
        // 为了让"查重 → 写入"这段窗口真的重叠，先垫几百个用户把扫描拖长，再多轮放大命中概率。
        for (int i = 0; i < 300; i++) {
            create("seed" + i, "seed" + i + "@example.com");
        }
        int rounds = 10;
        int racers = 8;
        List<String> violations = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(racers);
        try {
            for (int round = 0; round < rounds; round++) {
                String target = "dup" + round;
                List<String> ids = new ArrayList<>();
                for (int i = 0; i < racers; i++) {
                    ids.add(create("racer" + round + "-" + i, "racer" + round + "-" + i + "@example.com").id());
                }
                CountDownLatch start = new CountDownLatch(1);
                CountDownLatch done = new CountDownLatch(racers);
                AtomicInteger success = new AtomicInteger();
                for (String id : ids) {
                    pool.execute(() -> {
                        try {
                            start.await();
                            service.updateUser(id, UserUpdateRequest.builder().username(target).build());
                            success.incrementAndGet();
                        } catch (BusinessException ignored) {
                            // 预期：被别人抢先占用了
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    });
                }
                start.countDown();
                assertThat(done.await(20, TimeUnit.SECONDS)).isTrue();
                if (success.get() != 1) {
                    violations.add(target + " 成功 " + success.get() + " 次");
                }
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(violations)
                .as("同一个用户名被两个用户同时改成，说明更新路径的唯一性检查与写入不在同一个临界区")
                .isEmpty();
    }

    private List<String> usernames(String sortBy, String sortDir) {
        return service.listUsers(1, 10, sortBy, sortDir).data().stream().map(UserResponse::username).toList();
    }

    private List<String> emails(String sortBy, String sortDir) {
        return service.listUsers(1, 10, sortBy, sortDir).data().stream().map(UserResponse::email).toList();
    }

    private List<Integer> statuses(String sortBy, String sortDir) {
        return service.listUsers(1, 10, sortBy, sortDir).data().stream().map(UserResponse::status).toList();
    }

    @Test
    @DisplayName("邮箱唯一性大小写不敏感：Alice@Example.com 与 alice@example.com 是同一个邮箱")
    void emailUniquenessIgnoresCase() {
        create("frank", "Alice@Example.com");

        assertThatThrownBy(() -> create("frank2", "alice@example.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("邮箱已被注册");

        // 更新路径同样按大小写不敏感查重；但把自己原邮箱改成不同大小写不算占用
        UserResponse created = create("grace", "grace@example.com");
        assertThat(service.updateUser(created.id(),
                UserUpdateRequest.builder().email("GRACE@example.com").build()).email())
                .isEqualTo("GRACE@example.com");
        assertThatThrownBy(() -> service.updateUser(created.id(),
                UserUpdateRequest.builder().email("ALICE@EXAMPLE.COM").build()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("邮箱已被注册");
    }

    @Test
    @DisplayName("用户名仍然大小写敏感：alice 与 Alice 是两个账号")
    void usernameUniquenessKeepsCaseSensitivity() {
        create("alice", "cs1@example.com");

        assertThat(create("Alice", "cs2@example.com").username()).isEqualTo("Alice");
    }

    /** 直接看内存存储里的实体：密码这类字段不经过响应体，只能从这里验。 */
    @SuppressWarnings("unchecked")
    private java.util.Map<String, org.asura.restful.entity.User> storage() {
        return (java.util.Map<String, org.asura.restful.entity.User>)
                org.springframework.test.util.ReflectionTestUtils.getField(service, "userStorage");
    }

    private org.asura.restful.entity.User storedUser(String id) {
        return storage().get(id);
    }

    private String storedPassword(String id) {
        return storedUser(id).getPassword();
    }

    private static String sha256Hex(String raw) {
        try {
            return java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
