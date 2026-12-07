package org.asura.caffeine.repository;

import org.asura.caffeine.dto.UserDTO;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 模拟数据库。loadCount 用于验证"第二次请求没有打到库"。
 */
@Component
public class UserRepository {

    private final Map<Long, UserDTO> store = new ConcurrentHashMap<>();
    private final AtomicLong loadCount = new AtomicLong();

    public UserDTO findById(Long userId) {
        loadCount.incrementAndGet();
        return store.computeIfAbsent(userId, id -> new UserDTO(id, "用户_" + id, 25, "13800138000"));
    }

    public UserDTO save(UserDTO user) {
        store.put(user.getUserId(), user);
        return user;
    }

    public void delete(Long userId) {
        store.remove(userId);
    }

    public long loadCount() {
        return loadCount.get();
    }

    public void resetLoadCount() {
        loadCount.set(0);
    }
}
