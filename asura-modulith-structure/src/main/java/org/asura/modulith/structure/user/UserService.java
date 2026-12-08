package org.asura.modulith.structure.user;

import org.asura.modulith.structure.shared.exception.DuplicateUsernameException;
import org.asura.modulith.structure.shared.exception.UserNotFoundException;
import org.asura.modulith.structure.user.api.UserApi;
import org.asura.modulith.structure.user.dto.RegisterUserRequest;
import org.asura.modulith.structure.user.dto.UserView;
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
        String displayName = request.displayName() == null || request.displayName().isBlank()
                ? request.username()
                : request.displayName();
        long id = repository.insert(request.username(), displayName);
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
