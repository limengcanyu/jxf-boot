package org.asura.skywalking.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import org.apache.skywalking.apm.toolkit.trace.ActiveSpan;
import org.assertj.core.api.ThrowableAssert;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.asura.skywalking.converter.UserConverter;
import org.asura.skywalking.entity.User;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import org.asura.skywalking.dto.request.UserCreateRequest;
import org.asura.skywalking.dto.request.UserQueryRequest;
import org.asura.skywalking.dto.request.UserUpdateRequest;
import org.asura.skywalking.dto.response.PageResponse;
import org.asura.skywalking.dto.response.UserResponse;
import org.asura.skywalking.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 用户服务，纯单元（内存存储 + 同步 Executor，不起 Spring）。
 *
 * <p>每条用例 new 一个服务实例，存储天然隔离，不必清静态状态。
 *
 * <p>这里钉的是"失败路径"：邮箱重复、用户不存在、更新时邮箱被占、异步任务失败。
 * 这些分支如果不测，症状不是 500，而是"错误被当成成功"——比如更新接口把别人的邮箱改成
 * 已存在的邮箱却不报错，数据就悄悄变成两条同邮箱。
 */
class MyUserServiceImplTest {

    /** 同步执行，等价于"线程池永远有空闲线程" */
    private final Executor directExecutor = Runnable::run;

    /** 队列满、直接拒绝：CompletableFuture 会把它包成 CompletionException */
    private final Executor rejectingExecutor = command -> {
        throw new RejectedExecutionException("pool full");
    };

    private static UserCreateRequest create(String username, String email, String phone) {
        return UserCreateRequest.builder().username(username).email(email).phone(phone).build();
    }

    private BusinessException businessExceptionOf(ThrowableAssert.ThrowingCallable action) {
        return catchThrowableOfType(action, BusinessException.class);
    }

    @Test
    @DisplayName("创建：id 自增、创建与更新时间一致、字段原样回显")
    void createUserAssignsIdAndTimestamps() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

        UserResponse first = service.createUser(create("asura", "a@example.com", "13800138000"));
        UserResponse second = service.createUser(create("alice", "b@example.com", null));

        assertThat(first.id()).isEqualTo(1L);
        assertThat(second.id()).isEqualTo(2L);
        assertThat(first.email()).isEqualTo("a@example.com");
        assertThat(first.phone()).isEqualTo("13800138000");
        assertThat(first.createdAt()).isEqualTo(first.updatedAt()).isNotNull();
    }

    @Test
    @DisplayName("创建：邮箱重复抛 400，消息带出冲突的邮箱")
    void createUserRejectsDuplicateEmail() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("asura", "dup@example.com", null));

        BusinessException exception =
                businessExceptionOf(() -> service.createUser(create("other", "dup@example.com", null)));

        assertThat(exception.getCode()).isEqualTo(400);
        assertThat(exception.getMessage()).isEqualTo("邮箱已存在: dup@example.com");
    }

    @Test
    @DisplayName("查询：命中返回响应，未命中抛 404 并带出 id")
    void getUserById() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse created = service.createUser(create("asura", "a@example.com", null));

        assertThat(service.getUserById(created.id()).username()).isEqualTo("asura");

        BusinessException exception = businessExceptionOf(() -> service.getUserById(999L));
        assertThat(exception.getCode()).isEqualTo(404);
        assertThat(exception.getMessage()).isEqualTo("用户不存在，ID: 999");
    }

    @Test
    @DisplayName("更新：只改传入的字段，没传的保持原值")
    void updateUserOnlyTouchesProvidedFields() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse created = service.createUser(create("asura", "a@example.com", "13800138000"));

        UserResponse renamed = service.updateUser(created.id(),
                UserUpdateRequest.builder().username("asura2").build());
        assertThat(renamed.username()).isEqualTo("asura2");
        assertThat(renamed.email()).isEqualTo("a@example.com");
        assertThat(renamed.phone()).isEqualTo("13800138000");

        UserResponse rephoned = service.updateUser(created.id(),
                UserUpdateRequest.builder().phone("13900139000").build());
        assertThat(rephoned.phone()).isEqualTo("13900139000");
        assertThat(rephoned.username()).isEqualTo("asura2");

        // 三个字段都不传：只刷新 updatedAt，不把已有值清成 null
        UserResponse untouched = service.updateUser(created.id(), UserUpdateRequest.builder().build());
        assertThat(untouched.email()).isEqualTo("a@example.com");
    }

    @Test
    @DisplayName("创建：邮箱只差大小写也算重复，不能同一邮箱注册两次")
    void createRejectsEmailDifferingOnlyInCase() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("alice", "Case@Example.com", null));

        BusinessException exception = businessExceptionOf(
                () -> service.createUser(create("alice2", "case@example.com", null)));

        assertThat(exception.getCode()).isEqualTo(400);
        assertThat(exception.getMessage()).contains("case@example.com");
    }

    @Test
    @DisplayName("更新：改成别人邮箱的大小写变体也算冲突（否则两条记录同邮箱）")
    void updateRejectsEmailDifferingOnlyInCase() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("alice", "Case@Example.com", null));
        Long second = service.createUser(create("bob", "bob@example.com", null)).id();

        BusinessException exception = businessExceptionOf(() -> service.updateUser(second,
                UserUpdateRequest.builder().email("CASE@example.com").build()));

        assertThat(exception.getCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("更新：改成自己邮箱的大小写变体不算冲突，且新写法要落库")
    void updateAllowsOwnEmailCaseChange() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        Long id = service.createUser(create("alice", "Case@Example.com", null)).id();

        UserResponse response = service.updateUser(id,
                UserUpdateRequest.builder().email("case@example.com").build());

        assertThat(response.email()).isEqualTo("case@example.com");
    }

    @Test
    @DisplayName("分页：关键词只有空白当作没填，不能当成「搜一个空格」返回空列表")
    void pageTreatsBlankKeywordAsNoFilter() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("alice", "alice@example.com", null));
        service.createUser(create("bob", "bob@example.com", null));
        // 业务上不会有叫" "的用户，先把现状摆出来：两条都要出现
        UserQueryRequest blank = UserQueryRequest.builder().username("  ").pageNum(1).pageSize(10).build();

        assertThat(service.queryUsers(blank).total()).isEqualTo(2L);
    }

    @Test
    @DisplayName("更新：邮箱改成自己的邮箱不算冲突（excludeId 要生效）")
    void updateUserAllowsKeepingOwnEmail() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse created = service.createUser(create("asura", "a@example.com", null));

        UserResponse updated = service.updateUser(created.id(),
                UserUpdateRequest.builder().username("asura2").email("a@example.com").build());

        assertThat(updated.email()).isEqualTo("a@example.com");
    }

    @Test
    @DisplayName("更新：邮箱已被别人占用抛 400（不报错就会变成两条同邮箱）")
    void updateUserRejectsTakenEmail() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("asura", "a@example.com", null));
        UserResponse second = service.createUser(create("alice", "b@example.com", null));

        BusinessException exception = businessExceptionOf(() -> service.updateUser(second.id(),
                UserUpdateRequest.builder().email("a@example.com").build()));

        assertThat(exception.getCode()).isEqualTo(400);
        assertThat(exception.getMessage()).isEqualTo("邮箱已存在: a@example.com");
    }

    @Test
    @DisplayName("更新：邮箱改成没人用过的新邮箱能成功（冲突判断只在真的冲突时拦）")
    void updateUserAcceptsUnusedEmail() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse created = service.createUser(create("asura", "a@example.com", null));

        UserResponse updated = service.updateUser(created.id(),
                UserUpdateRequest.builder().email("new@example.com").build());

        assertThat(updated.email()).isEqualTo("new@example.com");
        assertThat(service.getUserById(created.id()).email()).isEqualTo("new@example.com");
    }

    @Test
    @DisplayName("更新：用户不存在抛 404，不会静默成功")
    void updateUserRejectsMissingUser() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

        BusinessException exception = businessExceptionOf(() -> service.updateUser(42L,
                UserUpdateRequest.builder().username("ghost").build()));

        assertThat(exception.getCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("删除：删掉后再查是 404；删不存在的抛 404")
    void deleteUser() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse created = service.createUser(create("asura", "a@example.com", null));

        service.deleteUser(created.id());
        assertThat(businessExceptionOf(() -> service.getUserById(created.id())).getCode()).isEqualTo(404);

        BusinessException exception = businessExceptionOf(() -> service.deleteUser(created.id()));
        assertThat(exception.getCode()).isEqualTo(404);
        assertThat(exception.getMessage()).isEqualTo("用户不存在，ID: " + created.id());
    }

    @Test
    @DisplayName("分页：用户名/邮箱模糊过滤，页码与每页数量为 null 时回落到 1 和 10")
    void queryUsersFiltersAndDefaults() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("asura", "a@example.com", null));
        service.createUser(create("alice", "alice@example.com", null));
        service.createUser(create("bob", "bob@other.com", null));

        PageResponse<UserResponse> byUsername = service.queryUsers(UserQueryRequest.builder()
                .username("ali").pageNum(null).pageSize(null).build());
        assertThat(byUsername.data()).extracting(UserResponse::username).containsExactly("alice");
        assertThat(byUsername.pageNum()).isEqualTo(1);
        assertThat(byUsername.pageSize()).isEqualTo(10);
        assertThat(byUsername.pages()).isEqualTo(1);

        PageResponse<UserResponse> byEmail = service.queryUsers(UserQueryRequest.builder()
                .email("other.com").build());
        assertThat(byEmail.data()).extracting(UserResponse::username).containsExactly("bob");
        assertThat(byEmail.total()).isEqualTo(1L);

        PageResponse<UserResponse> all = service.queryUsers(UserQueryRequest.builder().build());
        assertThat(all.total()).isEqualTo(3L);
        // 按创建时间倒序：最后建的排最前
        assertThat(all.data()).extracting(UserResponse::username).containsExactly("bob", "alice", "asura");
    }

    @Test
    @DisplayName("分页：页码越界返回空列表但 total 仍是全量（前端要靠 total 翻页）")
    void queryUsersOutOfRangeKeepsTotal() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("asura", "a@example.com", null));

        PageResponse<UserResponse> page = service.queryUsers(UserQueryRequest.builder()
                .pageNum(99).pageSize(10).build());

        assertThat(page.data()).isEmpty();
        assertThat(page.total()).isEqualTo(1L);
    }

    @Test
    @DisplayName("异步：同步 Executor 下三个任务合并成 4 个用户")
    void asyncGetUserMergesAllTasks() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

        assertThat(service.asyncGetUser())
                .extracting(UserResponse::username)
                .containsExactly("asura", "alice", "artanis", "bob");
    }

    @Test
    @DisplayName("异步：线程池拒绝也转成 500「异步任务执行失败」，不漏给兜底 handler")
    void asyncGetUserWrapsExecutorRejection() {
        MyUserServiceImpl service = new MyUserServiceImpl(rejectingExecutor);

        // supplyAsync 在 try 外时，execute 抛的 RejectedExecutionException 会直接冒到兜底 handler，
        // 用户看到的是"系统内部错误"；同一个接口两种失败两种说法。
        BusinessException exception = businessExceptionOf(service::asyncGetUser);

        assertThat(exception.getCode()).isEqualTo(500);
        assertThat(exception.getMessage()).isEqualTo("异步任务执行失败: pool full");
    }

    @Test
    @DisplayName("异步失败链路：线程池拒绝走同一句文案，不因为多了个接口就两种说法")
    void asyncFailureWrapsExecutorRejection() {
        MyUserServiceImpl service = new MyUserServiceImpl(rejectingExecutor);

        BusinessException exception = businessExceptionOf(service::asyncGetUserWithFailure);

        assertThat(exception.getCode()).isEqualTo(500);
        assertThat(exception.getMessage()).isEqualTo("异步任务执行失败: pool full");
    }

    @Test
    @DisplayName("异步：结果转换阶段抛 CompletionException 也转成 500，不漏给框架")
    void asyncGetUserWrapsConverterFailure() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        try (MockedStatic<UserConverter> converter = mockStatic(UserConverter.class)) {
            converter.when(() -> UserConverter.toResponse(any(User.class)))
                    .thenThrow(new CompletionException(new IllegalStateException("转换失败")));

            BusinessException exception = businessExceptionOf(service::asyncGetUser);

            assertThat(exception.getCode()).isEqualTo(500);
            assertThat(exception.getMessage()).isEqualTo("异步任务执行失败: 转换失败");
        }
    }

    @Test
    @DisplayName("异步失败链路：任务真的没失败时返回空列表，不为了演示硬造异常")
    void asyncFailureReturnsEmptyWhenTaskSucceeds() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.failingTask = () -> "ok";

        assertThat(service.asyncGetUserWithFailure()).isEmpty();
    }

    @Test
    @DisplayName("存量脏数据：字段为 null 的记录不能把过滤/查重打成 NPE")
    @SuppressWarnings("unchecked")
    void toleratesNullFieldsInStorage() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        Map<Long, User> storage = (Map<Long, User>) ReflectionTestUtils.getField(service, "userStorage");
        assertThat(storage).isNotNull();
        // email 和 username 都是 null：真实库里历史数据/手改数据完全可能长这样
        storage.put(99L, User.builder().id(99L).build());

        assertThat(service.createUser(create("alice", "alice@example.com", null)).id()).isEqualTo(1L);
        assertThat(service.queryUsers(UserQueryRequest.builder()
                .username("ali").pageNum(1).pageSize(10).build()).total()).isEqualTo(1L);
    }

    @Test
    @DisplayName("异步：只有真被中断才置中断标志，正常异常不能给线程打标记")
    void markInterruptOnlyForInterruptedException() {
        try {
            // 正常异常：不能置位，否则当前线程后续 IO 会莫名 ClosedByInterruptException
            MyUserServiceImpl.markInterruptIfNeeded(new IllegalStateException("x"));
            assertThat(Thread.currentThread().isInterrupted()).isFalse();

            MyUserServiceImpl.markInterruptIfNeeded(new InterruptedException("interrupted"));
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("异常文案：cause 没有 message 时退回类名，不能拼出「... : null」")
    void reasonOfFallsBackToClassName() {
        assertThat(MyUserServiceImpl.reasonOf(new IllegalStateException("boom"))).isEqualTo("boom");
        assertThat(MyUserServiceImpl.reasonOf(new IllegalStateException())).isEqualTo("IllegalStateException");
    }

    @Test
    @DisplayName("异步失败链路：任务里的异常被转成 500，消息带上原始 cause")
    void asyncFailureCarriesCauseMessage() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

        BusinessException exception = businessExceptionOf(service::asyncGetUserWithFailure);

        assertThat(exception.getCode()).isEqualTo(500);
        assertThat(exception.getMessage()).isEqualTo("异步任务执行失败: 模拟下游服务超时");
    }

    @Test
    @DisplayName("异步：正常完成后不给调用线程打中断标记（alt 分支只该在真被中断时置位）")
    void asyncGetUserDoesNotLeaveInterruptFlag() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

        service.asyncGetUser();

        assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }

    // —— 链路留痕：ActiveSpan.error/tag 是"只在 UI 里看得到"的副作用，最容易写成删了也绿 ——

    @Test
    @DisplayName("创建：邮箱重复要 ActiveSpan.error 留痕，否则 UI 里这个 span 不标红")
    void createUserMarksSpanErrorOnDuplicateEmail() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        service.createUser(create("alice", "alice@example.com", null));

        try (MockedStatic<ActiveSpan> span = mockStatic(ActiveSpan.class)) {
            BusinessException exception = businessExceptionOf(
                    () -> service.createUser(create("bob", "alice@example.com", null)));

            assertThat(exception.getCode()).isEqualTo(400);
            span.verify(() -> ActiveSpan.error("邮箱已存在: alice@example.com"));
        }
    }

    @Test
    @DisplayName("创建成功：按 biz.userId / biz.username 打两个 tag，顺序与取值都要钉住")
    void createUserTagsBizFields() {
        try (MockedStatic<ActiveSpan> span = mockStatic(ActiveSpan.class)) {
            MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

            UserResponse created = service.createUser(create("alice", "alice@example.com", null));

            span.verify(() -> ActiveSpan.tag("biz.userId", String.valueOf(created.id())));
            span.verify(() -> ActiveSpan.tag("biz.username", "alice"));
        }
    }

    @Test
    @DisplayName("查询不存在：ActiveSpan.error 带上 id，再抛 404")
    void findMarksSpanErrorWhenUserMissing() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);

        try (MockedStatic<ActiveSpan> span = mockStatic(ActiveSpan.class)) {
            BusinessException exception = businessExceptionOf(() -> service.getUserById(42L));

            assertThat(exception.getCode()).isEqualTo(404);
            span.verify(() -> ActiveSpan.error("用户不存在: 42"));
        }
    }

    @Test
    @DisplayName("更新成别人的邮箱：ActiveSpan.error 留痕，且原邮箱不被改")
    void updateUserMarksSpanErrorOnDuplicateEmail() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse alice = service.createUser(create("alice", "alice@example.com", null));
        service.createUser(create("bob", "bob@example.com", null));

        try (MockedStatic<ActiveSpan> span = mockStatic(ActiveSpan.class)) {
            BusinessException exception = businessExceptionOf(
                    () -> service.updateUser(alice.id(), UserUpdateRequest.builder()
                            .email("bob@example.com").build()));

            assertThat(exception.getCode()).isEqualTo(400);
            span.verify(() -> ActiveSpan.error("邮箱已被占用: bob@example.com"));
        }
        assertThat(service.getUserById(alice.id()).email()).isEqualTo("alice@example.com");
    }

    @Test
    @DisplayName("更新成功：updatedAt 必须刷新成当前时间（删掉就是「改了不记时间」）")
    void updateUserRefreshesUpdatedAt() {
        MyUserServiceImpl service = new MyUserServiceImpl(directExecutor);
        UserResponse created = service.createUser(create("alice", "alice@example.com", null));
        LocalDateTime longAgo = LocalDateTime.of(2000, 1, 1, 0, 0);
        Map<Long, User> storage = storageOf(service);
        storage.get(created.id()).setUpdatedAt(longAgo);

        UserResponse updated = service.updateUser(created.id(),
                UserUpdateRequest.builder().username("alice2").build());

        assertThat(updated.updatedAt()).isAfter(longAgo);
        assertThat(updated.createdAt()).isEqualTo(created.createdAt());
    }

    @Test
    @DisplayName("异步：cause 是 InterruptedException 时要给调用线程打中断标记，并 ActiveSpan.error")
    void asyncGetUserMarksInterruptAndSpanError() {
        Executor interruptOnce = command -> {
            throw new CompletionException(new InterruptedException("被中断"));
        };
        MyUserServiceImpl service = new MyUserServiceImpl(interruptOnce);

        try (MockedStatic<ActiveSpan> span = mockStatic(ActiveSpan.class)) {
            try {
                BusinessException exception = businessExceptionOf(service::asyncGetUser);

                assertThat(exception.getCode()).isEqualTo(500);
                assertThat(Thread.currentThread().isInterrupted())
                        .as("InterruptedException 必须把中断标记还给调用线程").isTrue();
                span.verify(() -> ActiveSpan.error(any(InterruptedException.class)));
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    @DisplayName("异步失败链路：同样要打中断标记并 ActiveSpan.error")
    void asyncGetUserWithFailureMarksInterruptAndSpanError() {
        Executor interruptOnce = command -> {
            throw new CompletionException(new InterruptedException("被中断"));
        };
        MyUserServiceImpl service = new MyUserServiceImpl(interruptOnce);

        try (MockedStatic<ActiveSpan> span = mockStatic(ActiveSpan.class)) {
            try {
                BusinessException exception = businessExceptionOf(service::asyncGetUserWithFailure);

                assertThat(exception.getCode()).isEqualTo(500);
                assertThat(Thread.currentThread().isInterrupted()).isTrue();
                span.verify(() -> ActiveSpan.error(any(InterruptedException.class)));
            } finally {
                Thread.interrupted();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Long, User> storageOf(MyUserServiceImpl service) {
        return (Map<Long, User>) ReflectionTestUtils.getField(service, "userStorage");
    }
}
