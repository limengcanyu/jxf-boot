package org.asura.caffeine.controller;

import java.util.Map;

import org.asura.caffeine.dto.GoodsDTO;
import jakarta.validation.Valid;
import org.asura.caffeine.dto.UserDTO;
import org.asura.caffeine.service.BizDataService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 业务接口：注解式缓存走 {@code /api/users}、{@code /api/goods}，手动操作缓存走 {@code /api/cache}。
 *
 * <p>查不到一律 404 + 结构化错误体，不再把 {@code null} 直接回给前端变成空 body + 200，
 * 也不再靠每个方法自己 {@code ResponseEntity.notFound().build()}——404 的判定收到 service 里，
 * 控制器只负责把结果交回去。
 */
@RestController
@RequestMapping("/api")
public class BizDataController {

    private final BizDataService bizDataService;

    public BizDataController(BizDataService bizDataService) {
        this.bizDataService = bizDataService;
    }

    @GetMapping("/users/{userId}")
    public UserDTO getUser(@PathVariable Long userId) {
        return bizDataService.getUserById(userId);
    }

    /**
     * 新建/更新用户。{@code @Valid} 不能省：{@code userId} 为空时 {@code @CachePut} 的
     * SpEL {@code #user.userId} 会 NPE 成 500，而空白名字、负年龄会原样写进缓存。
     */
    @PostMapping("/users")
    public UserDTO updateUser(@Valid @RequestBody UserDTO user) {
        return bizDataService.updateUser(user);
    }

    @DeleteMapping("/users/{userId}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long userId) {
        bizDataService.deleteUser(userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/goods/{goodsId}")
    public GoodsDTO getGoods(@PathVariable Long goodsId) {
        return bizDataService.getGoodsById(goodsId);
    }

    /** 手动写缓存；请求体里的 userId 必须与路径一致，不一致由 service 抛 400 */
    @PutMapping("/cache/users/{userId}")
    public ResponseEntity<Void> putCache(@PathVariable Long userId, @Valid @RequestBody UserDTO user) {
        bizDataService.putManualCache(userId, user);
        return ResponseEntity.noContent().build();
    }

    /** 手动读缓存，未命中返回 404 */
    @GetMapping("/cache/users/{userId}")
    public UserDTO getCache(@PathVariable Long userId) {
        return bizDataService.getManualCache(userId);
    }

    @DeleteMapping("/cache/users/{userId}")
    public ResponseEntity<Void> evictCache(@PathVariable Long userId) {
        bizDataService.evictManualCache(userId);
        return ResponseEntity.noContent().build();
    }

    /** 清空整个缓存空间；名字不存在由 GlobalExceptionHandler 转成 404 */
    @DeleteMapping("/cache/{cacheName}")
    public Map<String, String> clearCache(@PathVariable String cacheName) {
        bizDataService.clearCache(cacheName);
        return Map.of("cleared", cacheName);
    }
}