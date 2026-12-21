package org.asura.modulith.structure.user;

import java.net.URI;

import jakarta.validation.Valid;
import org.asura.modulith.structure.user.dto.RegisterUserRequest;
import org.asura.modulith.structure.user.dto.UserView;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /**
     * 201 要带 {@code Location}：调用方拿到的不是"创建好了"这句话，而是新资源的地址。
     * 只回状态码和 body 时，客户端只能自己按 {@code /api/users/{id}} 拼，一旦路径规则变了就断。
     */
    @PostMapping
    public ResponseEntity<UserView> register(@Valid @RequestBody RegisterUserRequest request) {
        UserView view = userService.register(request);
        return ResponseEntity.created(URI.create("/api/users/" + view.id())).body(view);
    }

    @GetMapping("/{id}")
    public UserView get(@PathVariable long id) {
        return userService.require(id);
    }
}
