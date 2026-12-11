package org.asura.skywalking.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.extern.slf4j.Slf4j;
import org.asura.skywalking.dto.request.UserCreateRequest;
import org.asura.skywalking.dto.request.UserQueryRequest;
import org.asura.skywalking.dto.request.UserUpdateRequest;
import org.asura.skywalking.dto.response.CommonResponse;
import org.asura.skywalking.dto.response.PageResponse;
import org.asura.skywalking.dto.response.UserResponse;
import org.asura.skywalking.service.MyUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 用户管理控制器
 */
@Slf4j
@RestController
@RequestMapping("/api/users")
@Tag(name = "用户管理", description = "用户 CRUD 与异步链路演示")
public class MyUserController {

    private final MyUserService myUserService;

    /** 构造注入：原来是字段 {@code @Autowired}，单测里不反射就换不掉依赖 */
    public MyUserController(MyUserService myUserService) {
        this.myUserService = myUserService;
    }

    /**
     * 创建用户
     *
     * @param request 创建用户请求
     * @return 用户响应
     */
    @Operation(summary = "创建用户", description = "邮箱重复返回 400")
    @PostMapping
    public ResponseEntity<CommonResponse<UserResponse>> createUser(@Valid @RequestBody UserCreateRequest request) {
        log.info("接收到创建用户请求: {}", request);
        UserResponse response = myUserService.createUser(request);
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(CommonResponse.success(response));
    }

    /**
     * 根据ID查询用户
     *
     * @param id 用户ID
     * @return 用户响应
     */
    @Operation(summary = "查询单个用户", description = "不存在返回 404")
    @GetMapping("/{id}")
    public ResponseEntity<CommonResponse<UserResponse>> getUserById(@PathVariable Long id) {
        log.info("接收到查询用户请求: id={}", id);
        UserResponse response = myUserService.getUserById(id);
        return ResponseEntity.ok(CommonResponse.success(response));
    }

    /**
     * 根据ID更新用户
     *
     * @param id      用户ID
     * @param request 更新用户请求
     * @return 用户响应
     */
    @Operation(summary = "更新用户", description = "只更新非空字段")
    @PutMapping("/{id}")
    public ResponseEntity<CommonResponse<UserResponse>> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody UserUpdateRequest request) {
        log.info("接收到更新用户请求: id={}, request={}", id, request);
        UserResponse response = myUserService.updateUser(id, request);
        return ResponseEntity.ok(CommonResponse.success(response));
    }

    /**
     * 根据ID删除用户
     *
     * @param id 用户ID
     * @return 空响应
     */
    @Operation(summary = "删除用户", description = "不存在返回 404")
    @DeleteMapping("/{id}")
    public ResponseEntity<CommonResponse<Void>> deleteUser(@PathVariable Long id) {
        log.info("接收到删除用户请求: id={}", id);
        myUserService.deleteUser(id);
        return ResponseEntity.ok(CommonResponse.success());
    }

    /**
     * 分页查询用户列表
     *
     * @param username 用户名（可选）
     * @param email    邮箱（可选）
     * @param pageNum  页码
     * @param pageSize 每页数量
     * @return 分页响应
     */
    @Operation(summary = "分页查询用户", description = "页码越界返回空列表；pageNum<1 或 pageSize 不在 1~100 返回 400")
    @GetMapping
    public ResponseEntity<CommonResponse<PageResponse<UserResponse>>> queryUsers(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String email,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于 0") Integer pageNum,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于 0")
            @Max(value = 100, message = "每页数量不能超过 100") Integer pageSize) {
        log.info("接收到分页查询用户请求: username={}, email={}, pageNum={}, pageSize={}",
                username, email, pageNum, pageSize);

        UserQueryRequest request = UserQueryRequest.builder()
                .username(username)
                .email(email)
                .pageNum(pageNum)
                .pageSize(pageSize)
                .build();

        PageResponse<UserResponse> response = myUserService.queryUsers(request);
        return ResponseEntity.ok(CommonResponse.success(response));
    }

    /**
     * 异步获取用户列表（SkyWalking 跨线程链路示例）
     *
     * @return 用户列表
     */
    @Operation(summary = "异步获取用户", description = "三个线程池任务，用 SupplierWrapper/RunnableWrapper 带上链路上下文")
    @GetMapping("/async")
    public ResponseEntity<CommonResponse<List<UserResponse>>> asyncGetUser() {
        log.info("接收到异步获取用户请求");
        List<UserResponse> response = myUserService.asyncGetUser();
        return ResponseEntity.ok(CommonResponse.success(response));
    }

    /**
     * 异步任务失败链路：任务里抛异常，被转成 500 + 业务异常体，同时日志里留下 cause
     *
     * @return 恒失败
     */
    @Operation(summary = "异步失败链路", description = "任务里抛异常，转成 500 并留下 cause 日志")
    @GetMapping("/async/failure")
    public ResponseEntity<CommonResponse<List<UserResponse>>> asyncGetUserWithFailure() {
        log.info("接收到异步失败演示请求");
        List<UserResponse> response = myUserService.asyncGetUserWithFailure();
        return ResponseEntity.ok(CommonResponse.success(response));
    }

}