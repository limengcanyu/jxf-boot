package org.asura.caffeine.controller;

import java.util.Map;

import org.asura.caffeine.dto.GoodsDTO;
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
 * <p>查不到一律 404，不再把 {@code null} 直接回给前端变成空 body + 200。
 * 这个分支只有在仓储层"查不到返回 null"之后才真实存在——整改前仓储用
 * {@code computeIfAbsent} 给任何 id 都造一个用户，404 永远走不到。
 */
@RestController
@RequestMapping("/api")
public class BizDataController {

    private final BizDataService bizDataService;

    public BizDataController(BizDataService bizDataService) {
        this.bizDataService = bizDataService;
    }

    @GetMapping("/users/{userId}")
    public ResponseEntity<UserDTO> getUser(@PathVariable Long userId) {
        UserDTO user = bizDataService.getUserById(userId);
        return user == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(user);
    }

    @PostMapping("/users")
    public UserDTO updateUser(@RequestBody UserDTO user) {
        return bizDataService.updateUser(user);
    }

    @DeleteMapping("/users/{userId}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long userId) {
        bizDataService.deleteUser(userId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/goods/{goodsId}")
    public ResponseEntity<GoodsDTO> getGoods(@PathVariable Long goodsId) {
        GoodsDTO goods = bizDataService.getGoodsById(goodsId);
        return goods == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(goods);
    }

    /** 手动写缓存 */
    @PutMapping("/cache/users/{userId}")
    public ResponseEntity<Void> putCache(@PathVariable Long userId, @RequestBody UserDTO user) {
        bizDataService.putManualCache(userId, user);
        return ResponseEntity.noContent().build();
    }

    /** 手动读缓存，未命中返回 404 */
    @GetMapping("/cache/users/{userId}")
    public ResponseEntity<UserDTO> getCache(@PathVariable Long userId) {
        UserDTO cached = bizDataService.getManualCache(userId);
        return cached == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(cached);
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