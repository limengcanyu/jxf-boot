package org.asura.mybatis.plus.web.dto;

import org.asura.mybatis.plus.domain.Address;
import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.domain.repository.AuditLogRepository;
import org.asura.mybatis.plus.domain.repository.UserRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 响应体的组装。
 * <p>
 * 这几个 {@code from} 是领域对象出网关前的最后一道转换：少映射一个字段，
 * 前端拿到的就是 null，而且编译器不会提醒。所以逐字段断言，而不是"不为空"。
 */
class WebDtosTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2024, 5, 1, 10, 0);

    @Test
    void userResponseExposesStatusNameAndDescription() {
        User user = User.reconstruct(1L, "alice", 28, "alice@example.com", UserStatus.DISABLED, 3L, NOW, NOW);

        UserResponse response = UserResponse.from(user);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.username()).isEqualTo("alice");
        assertThat(response.age()).isEqualTo(28);
        assertThat(response.email()).isEqualTo("alice@example.com");
        assertThat(response.status()).isEqualTo("DISABLED");
        assertThat(response.statusDescription()).isEqualTo("已禁用");
        assertThat(response.version()).isEqualTo(3L);
        assertThat(response.createdAt()).isEqualTo(NOW);
    }

    @Test
    void userSummaryResponseKeepsAddressCount() {
        UserSummaryResponse response = UserSummaryResponse.from(new UserRepository.UserSummary(1L, "alice", 28, 2));

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.username()).isEqualTo("alice");
        assertThat(response.age()).isEqualTo(28);
        assertThat(response.addressCount()).isEqualTo(2);
    }

    @Test
    void addressResponseMapsEveryField() {
        Address address = Address.reconstruct(11L, 7L, "张三", "13800138000", "文三路 100 号", NOW, NOW);

        AddressResponse response = AddressResponse.from(address);

        assertThat(response).isEqualTo(new AddressResponse(11L, 7L, "张三", "13800138000", "文三路 100 号"));
    }

    @Test
    void auditLogResponseMapsEveryField() {
        AuditLogRepository.Entry entry = new AuditLogRepository.Entry(1L, "ops-1", "小张", "t_user",
                "INSERT", "INSERT INTO t_user", NOW);

        AuditLogResponse response = AuditLogResponse.from(entry);

        assertThat(response).isEqualTo(new AuditLogResponse(1L, "ops-1", "小张", "t_user",
                "INSERT", "INSERT INTO t_user", NOW));
    }
}