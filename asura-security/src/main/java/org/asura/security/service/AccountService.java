package org.asura.security.service;

import org.asura.security.persist.UserAccount;
import org.asura.security.persist.UserAccountMapper;
import org.asura.security.exception.AccountNotFoundException;
import org.asura.security.exception.DuplicateUsernameException;
import org.springframework.dao.DuplicateKeyException;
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
        try {
            mapper.insert(account);
        } catch (DuplicateKeyException e) {
            // countByUsername 与 insert 之间不是原子的：两个并发注册都查到 0，唯一索引只放一个过。
            // 不接这个异常，第二个请求会变成 500，而它应该是 409。
            throw new DuplicateUsernameException(username);
        }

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

    /**
     * 启用 / 禁用账号。
     *
     * <p>存在性用 {@code findByUsername} 判断，<b>不要用 {@code updateEnabled} 的返回值</b>：
     * MySQL Connector/J 默认 {@code useAffectedRows=false}（返回匹配行数），一旦有人在连接串里加上
     * {@code useAffectedRows=true}，把已启用的账号再设一次 {@code enabled=true} 会返回 0 行，
     * 接口就变成"用户明明存在却报 404"。这个差异只在真库 + 特定驱动参数下出现，单测永远抓不到。
     */
    @Transactional
    public AccountSnapshot setEnabled(String username, boolean enabled) {
        if (mapper.findByUsername(username) == null) {
            throw new AccountNotFoundException(username);
        }
        mapper.updateEnabled(username, enabled);
        return requireSnapshot(username);
    }
}