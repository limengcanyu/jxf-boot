package org.asura.skywalking.service.impl;

import org.apache.skywalking.apm.toolkit.trace.ActiveSpan;
import org.apache.skywalking.apm.toolkit.trace.RunnableWrapper;
import org.apache.skywalking.apm.toolkit.trace.SupplierWrapper;
import org.apache.skywalking.apm.toolkit.trace.Trace;
import org.asura.skywalking.config.AsyncConfig;
import org.asura.skywalking.converter.UserConverter;
import org.asura.skywalking.dto.request.UserCreateRequest;
import org.asura.skywalking.dto.request.UserQueryRequest;
import org.asura.skywalking.dto.request.UserUpdateRequest;
import org.asura.skywalking.dto.response.PageResponse;
import org.asura.skywalking.dto.response.UserResponse;
import org.asura.skywalking.entity.User;
import org.asura.skywalking.exception.BusinessException;
import org.asura.skywalking.service.MyUserService;
import org.asura.skywalking.support.PageSupport;
import org.asura.skywalking.support.TraceIds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 用户服务（内存存储）。
 *
 * <p>三类 SkyWalking toolkit API 的用法都集中在这里：
 * <ul>
 *   <li>{@link Trace}：给方法起一个看得懂的 operationName，UI 里不再是一串 lambda 名字；</li>
 *   <li>{@link ActiveSpan}：往当前 span 上打业务标签，无 agent 时是 no-op，不抛异常；</li>
 *   <li>{@code SupplierWrapper} / {@code RunnableWrapper}：把当前链路上下文带到线程池线程里。</li>
 * </ul>
 */
@Service
public class MyUserServiceImpl implements MyUserService {

    private static final Logger log = LoggerFactory.getLogger(MyUserServiceImpl.class);

    private final Map<Long, User> userStorage = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicLong idGenerator = new AtomicLong(1);
    private final Executor asyncTaskExecutor;

    /** 构造注入：原来两个字段各自 {@code @Autowired}，@Qualifier 都没法写 */
    public MyUserServiceImpl(@Qualifier(AsyncConfig.EXECUTOR_NAME) Executor asyncTaskExecutor) {
        this.asyncTaskExecutor = asyncTaskExecutor;
    }

    @Override
    @Trace(operationName = "UserService/createUser")
    public UserResponse createUser(UserCreateRequest request) {
        log.info("创建用户: username={}, email={}, traceId={}",
                request.getUsername(), request.getEmail(), TraceIds.current());

        if (existsByEmail(request.getEmail(), null)) {
            // 失败也要在链路上留痕：ActiveSpan.error 让 UI 里这个 span 标红并带上原因
            ActiveSpan.error("邮箱已存在: " + request.getEmail());
            throw BusinessException.duplicate("邮箱", request.getEmail());
        }

        LocalDateTime now = LocalDateTime.now();
        long userId = idGenerator.getAndIncrement();
        User user = User.builder()
                .id(userId)
                .username(request.getUsername())
                .email(request.getEmail())
                .phone(request.getPhone())
                .createdAt(now)
                .updatedAt(now)
                .build();
        userStorage.put(userId, user);

        // 业务标签：UI 里能按 tag 搜索，比在 message 里拼字符串可靠
        ActiveSpan.tag("biz.userId", String.valueOf(userId));
        ActiveSpan.tag("biz.username", request.getUsername());

        log.info("用户创建成功: id={}", userId);
        return UserConverter.toResponse(user);
    }

    @Override
    @Trace(operationName = "UserService/getUserById")
    public UserResponse getUserById(Long id) {
        log.debug("查询用户: id={}", id);
        return UserConverter.toResponse(find(id));
    }

    @Override
    @Trace(operationName = "UserService/updateUser")
    public UserResponse updateUser(Long id, UserUpdateRequest request) {
        log.info("更新用户: id={}", id);
        User user = find(id);

        if (request.getUsername() != null) {
            user.setUsername(request.getUsername());
        }
        if (request.getEmail() != null && !request.getEmail().equals(user.getEmail())) {
            if (existsByEmail(request.getEmail(), id)) {
                ActiveSpan.error("邮箱已被占用: " + request.getEmail());
                throw BusinessException.duplicate("邮箱", request.getEmail());
            }
            user.setEmail(request.getEmail());
        }
        if (request.getPhone() != null) {
            user.setPhone(request.getPhone());
        }
        user.setUpdatedAt(LocalDateTime.now());

        log.info("用户更新成功: id={}", id);
        return UserConverter.toResponse(user);
    }

    @Override
    @Trace(operationName = "UserService/deleteUser")
    public void deleteUser(Long id) {
        log.info("删除用户: id={}", id);
        if (userStorage.remove(id) == null) {
            throw BusinessException.notFound("用户", id);
        }
    }

    @Override
    @Trace(operationName = "UserService/queryUsers")
    public PageResponse<UserResponse> queryUsers(UserQueryRequest request) {
        int pageNum = request.getPageNum() == null ? 1 : request.getPageNum();
        int pageSize = request.getPageSize() == null ? 10 : request.getPageSize();
        log.debug("分页查询用户: username={}, email={}, pageNum={}, pageSize={}",
                request.getUsername(), request.getEmail(), pageNum, pageSize);

        List<User> matched = userStorage.values().stream()
                .filter(u -> blankOrContains(request.getUsername(), u.getUsername()))
                .filter(u -> blankOrContains(request.getEmail(), u.getEmail()))
                // nullsFirst 再 reversed 等于 nullsLast：演示数据里可能有没设时间的对象，
                // 直接 comparing 会在 null 上抛 NPE
                .sorted(Comparator.comparing(User::getCreatedAt,
                        Comparator.nullsFirst(Comparator.<LocalDateTime>naturalOrder())).reversed())
                .toList();

        // 下标交给 PageSupport：页码越界回空列表，不再 subList 抛异常变 500
        List<UserResponse> rows = PageSupport.slice(matched, pageNum, pageSize).stream()
                .map(UserConverter::toResponse)
                .toList();
        return PageResponse.of(rows, pageNum, pageSize, matched.size());
    }

    /**
     * 异步合并三个任务的结果。
     *
     * <p>整改前的写法有三处问题：
     * <ol>
     *   <li>{@code allOf(...).join()} 抛的是 {@code CompletionException}（unchecked），
     *       而 catch 只接 {@code InterruptedException | ExecutionException | TimeoutException}，
     *       任务失败时异常直接穿透 → 500 且没有一条自己的日志；</li>
     *   <li>{@code join()} 已经等完了，后面再 {@code get(6, SECONDS)} 是多余的等待；</li>
     *   <li>catch 里对 {@code ExecutionException} / {@code TimeoutException} 也执行
     *       {@code Thread.currentThread().interrupt()}——中断标志只该在真的被中断时设置，
     *       给一个正常返回的线程打上中断标记，会让后续的 IO 莫名抛
     *       {@code ClosedByInterruptException}。</li>
     * </ol>
     */
    @Override
    @Trace(operationName = "UserService/asyncGetUser")
    public List<UserResponse> asyncGetUser() {
        log.info("异步获取用户列表, 当前 traceId={}", TraceIds.current());

        CompletableFuture<List<User>> first = CompletableFuture.supplyAsync(
                new SupplierWrapper<>(() -> {
                    // 有 agent 时这里的 traceId 与上面那行相同——上下文被 Wrapper 带过来了
                    log.debug("异步任务1 执行, traceId={}", TraceIds.current());
                    return List.of(
                            user(1L, "asura"), user(2L, "alice"));
                }),
                asyncTaskExecutor);

        CompletableFuture<List<User>> second = CompletableFuture.supplyAsync(
                new SupplierWrapper<>(() -> {
                    log.debug("异步任务2 执行, traceId={}", TraceIds.current());
                    return List.of(
                            user(3L, "artanis"), user(4L, "bob"));
                }),
                asyncTaskExecutor);

        CompletableFuture<Void> sideEffect = CompletableFuture.runAsync(
                new RunnableWrapper(() -> log.debug("异步任务3 执行（无返回值）, traceId={}", TraceIds.current())),
                asyncTaskExecutor);

        try {
            CompletableFuture.allOf(first, second, sideEffect).join();
            List<User> merged = new ArrayList<>(first.join());
            merged.addAll(second.join());
            return merged.stream().map(UserConverter::toResponse).toList();
        } catch (CompletionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            ActiveSpan.error(cause);
            log.error("异步任务执行失败", cause);
            throw BusinessException.internalError("异步任务执行失败");
        }
    }

    @Override
    @Trace(operationName = "UserService/asyncGetUserWithFailure")
    public List<UserResponse> asyncGetUserWithFailure() {
        log.info("异步失败链路演示, 当前 traceId={}", TraceIds.current());

        CompletableFuture<String> failing = CompletableFuture.supplyAsync(
                new SupplierWrapper<>(() -> {
                    throw new IllegalStateException("模拟下游服务超时");
                }),
                asyncTaskExecutor);

        try {
            CompletableFuture.allOf(failing).join();
            return List.of();
        } catch (CompletionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            ActiveSpan.error(cause);
            log.error("异步任务执行失败，已转成业务异常", cause);
            throw BusinessException.internalError("异步任务执行失败: " + cause.getMessage());
        }
    }

    private User find(Long id) {
        User user = userStorage.get(id);
        if (user == null) {
            ActiveSpan.error("用户不存在: " + id);
            throw BusinessException.notFound("用户", id);
        }
        return user;
    }

    private boolean existsByEmail(String email, Long excludeId) {
        return userStorage.values().stream()
                .anyMatch(u -> email.equals(u.getEmail()) && !u.getId().equals(excludeId));
    }

    private static boolean blankOrContains(String keyword, String value) {
        return keyword == null || keyword.isEmpty() || (value != null && value.contains(keyword));
    }

    private static User user(long id, String username) {
        return User.builder()
                .id(id)
                .username(username)
                .email(username + "@example.com")
                .build();
    }
}
