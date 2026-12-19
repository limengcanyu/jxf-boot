package org.asura.basic;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring 基础能力三件套在同一个进程里的演示。
 *
 * <p>整改前这个模块有<b>三个</b> {@code @SpringBootApplication}（annotation / aop / validation 各一个），
 * 想靠 {@code --spring.profiles.active} 切换演示。这件事做不到：
 * profile 只能换配置，换不了启动类。jar 的 {@code mainClass} 只能配一个，
 * 起 {@code AsuraAopApplication} 时被扫描的只有 {@code org.asura.aop}，
 * 另外两个包的组件根本不会注册——演示 annotation 时端口按 8080 起，
 * 但 {@code /audit/**} 一个都不存在。
 *
 * <p>现在只有一个启动类，扫 {@code org.asura}，三组演示同时在 8174 端口上可用。
 */
@SpringBootApplication
public class AsuraBasicApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraBasicApplication.class, args);
    }
}