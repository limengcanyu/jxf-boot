package org.asura.caffeine;

import org.asura.caffeine.dto.UserDTO;
import org.asura.caffeine.repository.UserRepository;
import org.asura.caffeine.service.BizDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 注解式缓存必须经过 Spring 代理才能生效，所以用容器测试验证：
 * @Cacheable 命中、@CachePut 覆盖、@CacheEvict 清除。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CacheAnnotationIT {

    @Autowired
    private BizDataService bizDataService;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void resetCount() {
        userRepository.resetLoadCount();
    }

    @Test
    @DisplayName("连续两次查询只打一次库")
    void cacheableHitsOnSecondCall() {
        bizDataService.getUserById(9001L);
        bizDataService.getUserById(9001L);

        assertThat(userRepository.loadCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("@CachePut 更新后缓存里是新值，且不需要重新回源")
    void cachePutReplacesValue() {
        bizDataService.getUserById(9002L);
        bizDataService.updateUser(new UserDTO(9002L, "改名后的用户", 30, "13900139000"));

        UserDTO cached = bizDataService.getUserById(9002L);

        assertThat(cached.getUserName()).isEqualTo("改名后的用户");
        assertThat(userRepository.loadCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("@CacheEvict 删除后再次查询会重新回源")
    void cacheEvictForcesReload() {
        bizDataService.getUserById(9003L);
        bizDataService.deleteUser(9003L);
        bizDataService.getUserById(9003L);

        assertThat(userRepository.loadCount()).isEqualTo(2);
    }
}
