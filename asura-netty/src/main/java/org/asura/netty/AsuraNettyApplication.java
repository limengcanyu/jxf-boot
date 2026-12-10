package org.asura.netty;

import org.asura.netty.properties.NettyProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(NettyProperties.class)
public class AsuraNettyApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraNettyApplication.class, args);
    }

}