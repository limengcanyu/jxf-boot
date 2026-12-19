package org.asura.shardingsphere;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.asura.shardingsphere.domain.Customer;
import org.asura.shardingsphere.service.CustomerService;
import org.asura.shardingsphere.service.dto.CreateCustomerCommand;
import org.asura.shardingsphere.config.PhysicalDataSourceRegistry;
import org.asura.shardingsphere.testsupport.AbstractShardingSphereIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 字段加密规格：应用层只认 {@code mobile}，物理库里只有 {@code mobile_cipher}。
 *
 * <p>断言直接读物理库（绕过 ShardingSphere），否则看到的永远是被解密后的明文。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("encrypt")
class EncryptColumnIT extends AbstractShardingSphereIT {

    @DynamicPropertySource
    static void shardingSphereProperties(DynamicPropertyRegistry registry) {
        registerDatabaseName(registry, "it_enc_db");
        registerDataSource(registry, "ds_0", "it_enc");
    }


    @Autowired
    CustomerService customerService;

    @Autowired
    PhysicalDataSourceRegistry registry;

    @Test
    void plainMobileIsRewrittenToCipherOnDisk() throws SQLException {
        Customer customer = customerService.register(new CreateCustomerCommand("周十", "13900007777"));

        String stored = rawCipherOf(customer.id());

        assertThat(stored).isNotBlank().isNotEqualTo("13900007777");
        // AES 输出是 Base64，长度按块对齐
        assertThat(stored).matches("^[A-Za-z0-9+/=]+$");
    }

    @Test
    void equalityQueryOnLogicalColumnStillHits() {
        customerService.register(new CreateCustomerCommand("吴一", "13800008888"));

        // WHERE mobile = ? 被改写成 WHERE mobile_cipher = AES(?)：明文查询照样命中
        assertThat(customerService.findByMobile("13800008888").mobile()).isEqualTo("13800008888");
    }

    @Test
    void plainColumnDoesNotExistInPhysicalTable() {
        assertThatThrownBy(() -> rawColumn("mobile"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("mobile");
    }

    private String rawCipherOf(Long customerId) throws SQLException {
        return rawColumn("mobile_cipher", customerId);
    }

    private String rawColumn(String column) throws SQLException {
        return rawColumn(column, null);
    }

    private String rawColumn(String column, Long customerId) throws SQLException {
        DataSource physical = registry.asDataSourceMap().get("ds_0");
        String sql = "SELECT `" + column + "` FROM t_customer"
                + (customerId == null ? " WHERE 1 = 0" : " WHERE customer_id = ?");
        try (Connection connection = physical.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            if (customerId != null) {
                statement.setLong(1, customerId);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getString(1) : null;
            }
        }
    }
}
