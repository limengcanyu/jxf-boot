package org.asura.shardingsphere;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;

class AsuraShardingSphereApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> spring = Mockito.mockStatic(SpringApplication.class)) {
            AsuraShardingSphereApplication.main(new String[] {"--spring.profiles.active=sharding-tables"});

            spring.verify(() -> SpringApplication.run(
                    AsuraShardingSphereApplication.class, new String[] {"--spring.profiles.active=sharding-tables"}));
        }
    }
}
