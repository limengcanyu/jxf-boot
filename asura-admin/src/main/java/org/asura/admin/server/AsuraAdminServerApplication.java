package org.asura.admin.server;

import de.codecentric.boot.admin.server.config.EnableAdminServer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 监控端。被监控端见 {@link org.asura.admin.client.AsuraAdminClientApplication}，
 * 两者是同一模块打出的两个 jar，各自把 profile 写死在启动类里，启动命令不需要额外参数。
 */
@EnableAdminServer
@SpringBootApplication
public class AsuraAdminServerApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(AsuraAdminServerApplication.class);
        application.setAdditionalProfiles("server");
        application.run(args);
    }

}