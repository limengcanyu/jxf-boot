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

        if (existsByUsername(request.getUsername(), null)) {
            throw BusinessException.badRequest("用户名已存在");
        }
        if (existsByEmail(request.getEmail(), null)) {
            throw BusinessException.badRequest("邮箱已被注册");
        }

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

        userStorage.put(user.getId(), user);
        log.info("用户创建成功: id={}", user.getId());
        return toResponse(user);
    }

    @Override
    public UserResponse getUserById(String id) {
        log.debug("查询用户: id={}", id);
        return toResponse(find(id));
    }

    @Override
    public PageResponse<UserResponse> listUsers(int page, int size, String sortBy, String sortDir) {
        log.debug("查询用户列表: page={}, size={}, sortBy={}, sortDir={}", page, size, sortBy, sortDir);

        List<User> users = new ArrayList<>(userStorage.values());
        users.sort(comparator(sortBy, sortDir));

        List<UserResponse> rows = PageSupport.slice(users, page, size).stream()
                .map(this::toResponse)
                .toList();
        return PageResponse.of(rows, page, size, users.size());
    }

    @Override
    public UserResponse updateUser(String id, UserUpdateRequest request) {
        log.info("更新用户: id={}", id);
        User user = find(id);

        if (request.getUsername() != null && !request.getUsername().equals(user.getUsername())) {
            if (existsByUsername(request.getUsername(), id)) {
                throw BusinessException.badRequest("用户名已存在");
            }
            user.setUsername(request.getUsername());
        }
        if (request.getEmail() != null && !request.getEmail().equals(user.getEmail())) {
            if (existsByEmail(request.getEmail(), id)) {
                throw BusinessException.badRequest("邮箱已被注册");
            }
            user.setEmail(request.getEmail());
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

    private boolean existsByEmail(String email, String excludeId) {
        return userStorage.values().stream()
                .filter(u -> excludeId == null || !u.getId().equals(excludeId))
                .anyMatch(u -> email.equals(u.getEmail()));
    }

    private Comparator<User> comparator(String sortBy, String sortDir) {
        Comparator<User> by = switch (sortBy == null ? "" : sortBy) {
            case "username" -> Comparator.comparing(User::getUsername);
            case "email" -> Comparator.comparing(User::getEmail);
            case "status" -> Comparator.comparing(User::getStatus);
            default -> Comparator.comparing(User::getCreatedAt);
        };
        return "asc".equalsIgnoreCase(sortDir) ? by : by.reversed();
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
