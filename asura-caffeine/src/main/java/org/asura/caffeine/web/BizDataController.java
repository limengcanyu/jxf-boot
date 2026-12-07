package org.asura.caffeine.web;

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

import java.util.Map;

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
    public GoodsDTO getGoods(@PathVariable Long goodsId) {
        return bizDataService.getGoodsById(goodsId);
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

    @DeleteMapping("/cache/{cacheName}")
    public Map<String, String> clearCache(@PathVariable String cacheName) {
        bizDataService.clearCache(cacheName);
        return Map.of("cleared", cacheName);
    }
}
