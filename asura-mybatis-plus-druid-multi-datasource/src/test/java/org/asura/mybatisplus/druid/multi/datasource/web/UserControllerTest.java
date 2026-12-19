package org.asura.mybatisplus.druid.multi.datasource.web;

import java.time.Instant;
import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.service.UserService;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.UserResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserControllerTest {

    private static final User ALICE = new User(1L, "alice", "爱丽丝", 2, Instant.EPOCH);

    private final UserService userService = mock(UserService.class);

    private final UserController controller = new UserController(userService);

    @Test
    @DisplayName("列表映射用户库数据")
    void listMapsUsers() {
        when(userService.findAll()).thenReturn(List.of(ALICE));

        List<UserResponse> body = controller.list();

        assertThat(body).hasSize(1);
        assertThat(body.get(0).username()).isEqualTo("alice");
        assertThat(body.get(0).orderCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("按 id 查询映射")
    void getMapsUser() {
        when(userService.require(1L)).thenReturn(ALICE);

        assertThat(controller.get(1L).displayName()).isEqualTo("爱丽丝");
    }

}