package org.asura.skywalking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.asura.skywalking.dto.request.UserCreateRequest;
import org.asura.skywalking.dto.request.UserQueryRequest;
import org.asura.skywalking.dto.request.UserUpdateRequest;
import org.asura.skywalking.dto.response.CommonResponse;
import org.asura.skywalking.dto.response.PageResponse;
import org.asura.skywalking.dto.response.UserResponse;
import org.asura.skywalking.service.MyUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 控制器契约，纯单元（服务用 Mockito 替身）。
 *
 * <p>MockMvc 那套测试只能走到"服务真的抛异常"的分支；控制器自己决定的
 * 状态码（创建返回 201）和分页参数组装（{@code @RequestParam} → {@code UserQueryRequest}）
 * 在这里直接断言，比发 HTTP 更快，也能精确验证"传了什么给服务"。
 */
class MyUserControllerUnitTest {

    private final MyUserService service = mock(MyUserService.class);
    private final MyUserController controller = new MyUserController(service);

    private static UserResponse sample() {
        return new UserResponse(1L, "asura", "a@example.com", "13800138000", null, null);
    }

    @Test
    @DisplayName("创建：201 CREATED，body 里是服务返回的用户")
    void createReturnsCreated() {
        when(service.createUser(any())).thenReturn(sample());

        ResponseEntity<CommonResponse<UserResponse>> response =
                controller.createUser(UserCreateRequest.builder().username("asura").email("a@example.com").build());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody().code()).isZero();
        assertThat(response.getBody().data().username()).isEqualTo("asura");
    }

    @Test
    @DisplayName("分页：四个查询参数按原样组装成 UserQueryRequest")
    void queryUsersBuildsRequest() {
        when(service.queryUsers(any())).thenReturn(PageResponse.of(List.of(sample()), 2, 5, 6));

        controller.queryUsers("asu", "example.com", 2, 5);

        verify(service).queryUsers(eq(UserQueryRequest.builder()
                .username("asu").email("example.com").pageNum(2).pageSize(5).build()));
    }

    @Test
    @DisplayName("更新：委托给服务并原样返回")
    void updateDelegates() {
        when(service.updateUser(eq(1L), any())).thenReturn(sample());

        ResponseEntity<CommonResponse<UserResponse>> response =
                controller.updateUser(1L, UserUpdateRequest.builder().username("asura").build());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data().id()).isEqualTo(1L);
    }

    @Test
    @DisplayName("删除：200 + data 为 null")
    void deleteReturnsEmptyBody() {
        ResponseEntity<CommonResponse<Void>> response = controller.deleteUser(1L);

        verify(service).deleteUser(1L);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().code()).isZero();
        assertThat(response.getBody().data()).isNull();
    }

    @Test
    @DisplayName("异步失败接口：服务正常返回时也走 200，不把空结果当错误")
    void asyncFailureEndpointReturnsListWhenNoError() {
        when(service.asyncGetUserWithFailure()).thenReturn(List.of(sample()));

        ResponseEntity<CommonResponse<List<UserResponse>>> response = controller.asyncGetUserWithFailure();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().data()).hasSize(1);
    }
}