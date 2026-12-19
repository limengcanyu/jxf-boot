package org.asura.skywalking.service;

import org.asura.skywalking.dto.request.UserCreateRequest;
import org.asura.skywalking.dto.request.UserQueryRequest;
import org.asura.skywalking.dto.request.UserUpdateRequest;
import org.asura.skywalking.dto.response.PageResponse;
import org.asura.skywalking.dto.response.UserResponse;

import java.util.List;

/** 用户服务 */
public interface MyUserService {

    UserResponse createUser(UserCreateRequest request);

    UserResponse getUserById(Long id);

    UserResponse updateUser(Long id, UserUpdateRequest request);

    void deleteUser(Long id);

    PageResponse<UserResponse> queryUsers(UserQueryRequest request);

    /** 跨线程拿链路：演示 {@code SupplierWrapper} / {@code RunnableWrapper} */
    List<UserResponse> asyncGetUser();

    /** 异步任务抛异常时的表现：演示失败链路不被吞 */
    List<UserResponse> asyncGetUserWithFailure();
}
