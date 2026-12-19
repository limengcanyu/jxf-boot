package org.asura.caffeine.service;

import org.asura.caffeine.dto.GoodsDTO;
import org.asura.caffeine.dto.UserDTO;

public interface BizDataService {

    UserDTO getUserById(Long userId);

    UserDTO updateUser(UserDTO user);

    void deleteUser(Long userId);

    GoodsDTO getGoodsById(Long goodsId);

    void putManualCache(Long userId, UserDTO user);

    UserDTO getManualCache(Long userId);

    void evictManualCache(Long userId);

    void clearCache(String cacheName);
}
