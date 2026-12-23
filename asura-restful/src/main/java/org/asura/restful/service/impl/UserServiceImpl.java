package org.asura.restful.service.impl;

import org.asura.restful.dto.request.UserCreateRequest;
import org.asura.restful.dto.request.UserUpdateRequest;
import org.asura.restful.dto.response.PageResponse;
import org.asura.restful.dto.response.UserResponse;
import org.asura.restful.entity.User;
import org.asura.restful.exception.BusinessException;
import org.asura.restful.service.UserService;
import org.asura.restful.util.PageSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class UserServiceImpl implements UserService {

    private static final Logger log = LoggerFactory.getLogger(UserServiceImpl.class);

    private final Map<String, User> userStorage = new ConcurrentHashMap<>();

    @Override
    public UserResponse createUser(UserCreateRequest request) {
        log.info("创建用户: username={}, email={}", request.getUsername(), request.getEmail());

        LocalDateTime now = LocalDateTime.now();
        User user = User.builder()
                .id(UUID.randomUUID().toString())
                .username(request.getUsername())
                .email(request.getEmail())
                .phone(request.getPhone())
                .password(hashPassword(request.getPassword()))
                .nickname(request.getNickname() != null ? request.getNickname() : request.getUsername())
                .status(1)
                .createdAt(now)
                .updatedAt(now)
                .build();

        // 查重与写入必须在同一个临界区：分成两步的话，两个并发注册请求可以都通过查重，
        // 各自写入不同的 id、同一个用户名，唯一性等于没做。锁的是 map 本身，
        // 同一时刻只允许一个创建者走完"查重 + 落库"。
        synchronized (userStorage) {
            if (existsByUsername(user.getUsername(), null)) {
                throw BusinessException.badRequest("用户名已存在");
            }
            if (existsByEmail(user.getEmail(), null)) {
                throw BusinessException.badRequest("邮箱已被注册");
            }
            userStorage.put(user.getId(), user);
        }
        log.info("用户创建成功: id={}", user.getId());
        return toResponse(user);
    }

    @Override
    public UserResponse getUserById(String id) {
        log.debug("查询用户: id={}", id);
        return snapshot(find(id));
    }

    @Override
    public PageResponse<UserResponse> listUsers(int page, int size, String sortBy, String sortDir) {
        log.debug("查询用户列表: page={}, size={}, sortBy={}, sortDir={}", page, size, sortBy, sortDir);

        List<User> users = new ArrayList<>(userStorage.values());
        users.sort(comparator(sortBy, sortDir));

        List<UserResponse> rows = PageSupport.slice(users, page, size).stream()
                .map(this::snapshot)
                .toList();
        return PageResponse.of(rows, page, size, users.size());
    }

    @Override
    public UserResponse updateUser(String id, UserUpdateRequest request) {
        log.info("更新用户: id={}", id);

        // 两层锁，管的是两件不同的事，缺一层都不成立：
        //
        // 1. 外层锁 userStorage（与 createUser 同一把）：唯一性检查是"扫全库"、写入也落在全库，
        //    两者必须在同一个临界区。只锁 user 不够——它只能串行化"同一个用户"的修改；
        //    两个**不同**用户同时改成同一个用户名时，各自持有自己的 user 锁，都能扫到
        //    "这个名字没人用"，然后各自写进去。实测 300 个存量用户 + 8 个并发改名，
        //    一轮里就出现 2 个 200（UserServiceImplTest#concurrentUpdateAcrossUsersKeepsUsernameUnique）。
        //    顺带把 find 也挪进这把锁：已被删除的用户不该在并发更新里"复活"成一个 200。
        // 2. 内层锁 user：snapshot 读快照也拿的是这把锁。字段是逐个 set 的，
        //    不锁就可能读到"改了一半"的组合（新用户名配旧邮箱）。
        //
        // 所有校验必须在任一赋值之前全部跑完：原来是"改一个字段、查下一个字段"，
        // 请求 {username: alice2, email: 别人在用} 会在返回 400 的同时把用户名改掉。
        synchronized (userStorage) {
            User user = find(id);
            synchronized (user) {
                String newUsername = request.getUsername();
                String newEmail = request.getEmail();
                if (newUsername != null && !newUsername.equals(user.getUsername())
                        && existsByUsername(newUsername, id)) {
                    throw BusinessException.badRequest("用户名已存在");
                }
                if (newEmail != null && !newEmail.equalsIgnoreCase(user.getEmail())
                        && existsByEmail(newEmail, id)) {
                    throw BusinessException.badRequest("邮箱已被注册");
                }

                if (newUsername != null) {
                    user.setUsername(newUsername);
                }
                if (newEmail != null) {
                    user.setEmail(newEmail);
                }
                if (request.getPhone() != null) {
                    user.setPhone(request.getPhone());
                }
                if (request.getPassword() != null) {
                    user.setPassword(hashPassword(request.getPassword()));
                }
                if (request.getNickname() != null) {
                    user.setNickname(request.getNickname());
                }
                if (request.getStatus() != null) {
                    user.setStatus(request.getStatus());
                }

                user.setUpdatedAt(LocalDateTime.now());
                log.info("用户更新成功: id={}", id);
                return toResponse(user);
            }
        }
    }

    @Override
    public void deleteUser(String id) {
        log.info("删除用户: id={}", id);
        if (userStorage.remove(id) == null) {
            throw BusinessException.notFound("用户不存在");
        }
        log.info("用户删除成功: id={}", id);
    }

    private User find(String id) {
        User user = userStorage.get(id);
        if (user == null) {
            throw BusinessException.notFound("用户不存在");
        }
        return user;
    }

    /**
     * 唯一性检查。原来 create/update 各写一遍，且 {@code u.getEmail().equals(...)} 在脏数据为空时会 NPE。
     *
     * <p>先过滤掉"自己"再比对，而不是写成 {@code equals && !id.equals(excludeId)}：
     * 后者把"排除自己"藏在第二个条件里，读起来像是用户名判断的一部分。
     */
    private boolean existsByUsername(String username, String excludeId) {
        return userStorage.values().stream()
                .filter(u -> excludeId == null || !u.getId().equals(excludeId))
                .anyMatch(u -> username.equals(u.getUsername()));
    }

    /**
     * 邮箱按大小写不敏感比对，用户名保留大小写敏感。
     *
     * <p>原实现两个都用 {@code equals}，实测 {@code Alice@Example.com} 与
     * {@code alice@example.com} 能注册成两个账号——同一个邮箱等于被注册了两次，
     * 后续找回密码、发通知都会撞上"一个邮箱对应多个用户"。
     * 用户名保持敏感是有意的（同 Unix/域账号习惯，{@code alice} 与 {@code Alice} 视为两人）。
     */
    private boolean existsByEmail(String email, String excludeId) {
        return userStorage.values().stream()
                .filter(u -> excludeId == null || !u.getId().equals(excludeId))
                .anyMatch(u -> email.equalsIgnoreCase(u.getEmail()));
    }

    /**
     * 排序白名单。
     *
     * <p>原来 {@code default} 静默回落成 {@code createdAt}：{@code ?sortBy=id}、{@code ?sortBy=password}
     * 都返回 200，客户端以为按自己指定的字段排好了，实际拿到的是创建时间序——排序没生效不会报错，
     * 只有翻到第二页发现顺序不对才看得出来。本模块的 JSON 侧已经开着
     * {@code fail-on-unknown-properties: true}（拼错字段直接 400），排序字段却宽容，同一份接口两套脾气。
     *
     * <p>现在未知字段直接 400 并列出可选值。空值（没传、或 {@code ?sortBy=}）仍按 createdAt 排。
     */
    private Comparator<User> comparator(String sortBy, String sortDir) {
        Comparator<User> by = switch (sortBy == null ? "" : sortBy) {
            case "" -> Comparator.comparing(User::getCreatedAt);
            case "username" -> Comparator.comparing(User::getUsername);
            case "email" -> Comparator.comparing(User::getEmail);
            case "status" -> Comparator.comparing(User::getStatus);
            default -> throw BusinessException.badRequest(
                    "不支持的排序字段: " + sortBy + "，可选 createdAt、username、email、status");
        };
        return "asc".equalsIgnoreCase(sortDir) ? by : by.reversed();
    }

    /** 在对象锁内取快照：字段是逐个 set 的，不加锁可能读到"改了一半"的组合 */
    private UserResponse snapshot(User user) {
        synchronized (user) {
            return toResponse(user);
        }
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getPhone(),
                user.getNickname(),
                user.getStatus(),
                user.getCreatedAt(),
                user.getUpdatedAt());
    }

    /** SHA-256 十六进制。演示用，不是生产级密码存储——真实项目该用 bcrypt/argon2 加盐 */
    private String hashPassword(String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(password.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw BusinessException.internalError("密码加密失败");
        }
    }
}
