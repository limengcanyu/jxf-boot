package org.asura.modulith.structure.user;

import org.asura.modulith.structure.shared.exception.DuplicateUsernameException;
import org.asura.modulith.structure.shared.exception.UserNotFoundException;
import org.asura.modulith.structure.user.api.UserApi;
import org.asura.modulith.structure.user.dto.RegisterUserRequest;
import org.asura.modulith.structure.user.dto.UserView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户模块的业务实现，同时也是 {@link UserApi} 的实现。
 * <p>
 * 直接实现接口而不是再套一层 impl：一个类、一条调用链，
 * 外部通过 {@code user.api} 的接口类型注入，仍然拿不到这里的方法。
 */
@Service
public class UserService implements UserApi {

    private final UserRepository repository;

    public UserService(UserRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public UserView register(RegisterUserRequest request) {
        if (repository.countByUsername(request.username()) > 0) {
            throw new DuplicateUsernameException(request.username());
        }
        // 两端空格要裁掉再判空：@Size 只看长度，前端传 "   Bob   " 会原样入库，
        // 后续按显示名做等值查询、导出、排序时都对不上
        String given = request.displayName() == null ? "" : request.displayName().strip();
        String displayName = given.isEmpty() ? request.username() : given;
        long id;
        try {
            id = repository.insert(request.username(), displayName);
        } catch (DuplicateKeyException e) {
            // countByUsername 与 insert 之间不是原子的：两个并发注册都查到 0，数据库唯一键只放一个过。
            // 不接这个异常的话，重名请求会变成 500，而调用方看到的应该是 409。
            throw new DuplicateUsernameException(request.username());
        }
        return repository.findById(id).map(UserView::from)
                .orElseThrow(() -> new IllegalStateException("刚插入的用户查不到，事务隔离级别有问题"));
    }

    public UserView require(long userId) {
        return repository.findById(userId).map(UserView::from)
                .orElseThrow(() -> new UserNotFoundException(userId));
    }

    @Override
    public void requireExists(long userId) {
        if (!repository.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }
    }
}
