package org.asura.caffeine.repository;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.asura.caffeine.dto.UserDTO;
import org.springframework.stereotype.Repository;

/**
 * 模拟数据库。loadCount 用于验证"第二次请求没有打到库"。
 *
 * <p>{@link #findById} 查不到就返回 {@code null}，不再像整改前那样用
 * {@code computeIfAbsent} 随手造一个用户。这一条是关键：只有当"查不到"真实存在时，
 * {@code @Cacheable(unless = "#result == null")} 才不是一句空话——否则任何 id 都能查出人，
 * "不缓存空值"这条要点永远验证不到，接口也不可能返回 404。
 */
@Repository
public class UserRepository {

    private final Map<Long, UserDTO> store = new ConcurrentHashMap<>();
    private final AtomicLong loadCount = new AtomicLong();

    public UserRepository() {
        store.put(1L, new UserDTO(1L, "张三", 28, "13800138000"));
        store.put(2L, new UserDTO(2L, "李四", 35, "13900139000"));
    }

    /** 查不到返回 null，调用方自己决定是 404 还是不写缓存 */
    public UserDTO findById(Long userId) {
        loadCount.incrementAndGet();
        return store.get(userId);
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