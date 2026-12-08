package org.asura.security.service;

import org.asura.security.persist.UserAccount;
import org.asura.security.persist.UserAccountMapper;
import org.asura.security.service.exception.AccountNotFoundException;
import org.asura.security.service.exception.DuplicateUsernameException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 账号的注册、查询与启停。
 * <p>
 * 注册必须在一个事务里完成"建用户 + 授默认角色"。这两步拆开是典型的静默事故：
 * 用户建出来了、角色没授上，登录成功但每个接口都 403，而且从数据库里看不出是"漏了一步"。
 */
@Service
public class AccountService {

    /** 注册后自动获得的角色。 */
    static final String DEFAULT_ROLE = "ROLE_USER";

    private final UserAccountMapper mapper;
    private final PasswordEncoder passwordEncoder;

    public AccountService(UserAccountMapper mapper, PasswordEncoder passwordEncoder) {
        this.mapper = mapper;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public AccountSnapshot register(String username, String rawPassword, String email, String fullName) {
        if (mapper.countByUsername(username) > 0) {
            throw new DuplicateUsernameException(username);
        }

        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setPassword(passwordEncoder.encode(rawPassword));
        account.setEmail(email);
        account.setFullName(fullName);
        account.setEnabled(true);
        mapper.insert(account);

        if (mapper.insertRoleByName(account.getId(), DEFAULT_ROLE) != 1) {
            // 角色表是基础设施，缺了就说明初始化脚本没跑对，直接失败比留个无角色账号好
            throw new IllegalStateException("角色 " + DEFAULT_ROLE + " 未初始化，请检查 db/data.sql");
        }

        return new AccountSnapshot(account.getUsername(), account.getEmail(), account.getFullName(),
                account.isEnabled(), List.of(DEFAULT_ROLE));
    }

    public AccountSnapshot requireSnapshot(String username) {
        UserAccount account = mapper.findByUsername(username);
        if (account == null) {
            throw new AccountNotFoundException(username);
        }
        return new AccountSnapshot(account.getUsername(), account.getEmail(), account.getFullName(),
                account.isEnabled(), mapper.findRoleNames(account.getId()));
    }

    public List<AccountSummary> listAll() {
        return mapper.findAll().stream().map(AccountSummary::from).toList();
    }

    @Transactional
    public AccountSnapshot setEnabled(String username, boolean enabled) {
        if (mapper.updateEnabled(username, enabled) == 0) {
            throw new AccountNotFoundException(username);
        }
        return requireSnapshot(username);
    }
}