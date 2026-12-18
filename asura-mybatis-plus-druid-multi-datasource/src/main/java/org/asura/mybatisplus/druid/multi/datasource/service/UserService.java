package org.asura.mybatisplus.druid.multi.datasource.service;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.UseDataSource;
import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.UserRepository;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户服务，全部方法跑在用户库上。
 *
 * <p>{@code @UseDataSource} 与 {@code @Transactional} 写在同一个方法上，切面 order 更小（更外层），
 * 所以顺序是“先切库，再开事务”，事务拿到的就是用户库的连接。
 */
@Service
public class UserService {

    private final UserRepository userRepository;

    public UserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @UseDataSource(Database.USER)
    public List<User> findAll() {
        return userRepository.findAll();
    }

    @UseDataSource(Database.USER)
    public User require(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("用户", id));
    }

    @UseDataSource(Database.USER)
    @Transactional
    public void incrementOrderCount(Long id) {
        if (userRepository.incrementOrderCount(id) == 0) {
            throw ResourceNotFoundException.of("用户", id);
        }
    }

    /**
     * 补偿用：把下单计数减回去。
     *
     * @return 是否真的改到了行。返回 {@code false} 说明用户行已经不在了，
     *         补偿没有落地——调用方必须留痕，不能当成补偿成功
     */
    @UseDataSource(Database.USER)
    @Transactional
    public boolean decrementOrderCount(Long id) {
        return userRepository.decrementOrderCount(id) > 0;
    }
}
