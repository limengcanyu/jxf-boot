package org.asura.database;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;

class AsuraDatabaseSamplesApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> spring = Mockito.mockStatic(SpringApplication.class)) {
            AsuraDatabaseSamplesApplication.main(new String[] {"--spring.profiles.active=jdbc"});

            spring.verify(() -> SpringApplication.run(
                    AsuraDatabaseSamplesApplication.class, new String[] {"--spring.profiles.active=jdbc"}));
        }
    }
}
