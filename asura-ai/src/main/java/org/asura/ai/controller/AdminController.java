package org.asura.ai.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.asura.ai.dto.PageResponse;
import org.asura.ai.entity.OperationLog;
import org.asura.ai.entity.User;
import org.asura.ai.exception.ResourceNotFoundException;
import org.asura.ai.mapper.UserMapper;
import org.asura.ai.service.OperationLogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private OperationLogService operationLogService;

    @GetMapping("/users")
    public ResponseEntity<List<User>> getAllUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {

        // 原来这两个参数声明了却没用：selectList(null) 把整张 users 表返回。
        // 现在按 MyBatis-Plus 的 Page 真分页，page 从 0 开始（Page.current 从 1 开始，所以 +1）。
        PageResponse.requireValidPage(page, size);
        Page<User> request = new Page<>((long) page + 1, size);
        return ResponseEntity.ok(userMapper.selectPage(request, null).getRecords());
    }

    // 主键类型跟着实体走：User.id 是 String，早先这里写 Long，客户端拿真实 id（uuid 形态）
    // 直接 400 类型转换失败，数字串则查不到人
    @GetMapping("/users/{id}")
    public ResponseEntity<User> getUserById(@PathVariable String id) {
        User user = userMapper.selectById(id);
        if (user != null) {
            return ResponseEntity.ok(user);
        }
        throw new ResourceNotFoundException("用户不存在：" + id);
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable String id) {
        if (userMapper.selectById(id) != null) {
            userMapper.deleteById(id);
            return ResponseEntity.noContent().build();
        }
        throw new ResourceNotFoundException("用户不存在：" + id);
    }

    @GetMapping("/logs")
    public ResponseEntity<List<OperationLog>> getLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        List<OperationLog> logs = operationLogService.getAllLogs(page, size);
        return ResponseEntity.ok(logs);
    }

    @GetMapping("/logs/user/{userId}")
    public ResponseEntity<List<OperationLog>> getLogsByUser(@PathVariable String userId) {
        return ResponseEntity.ok(operationLogService.getLogsByUserId(userId));
    }
}
