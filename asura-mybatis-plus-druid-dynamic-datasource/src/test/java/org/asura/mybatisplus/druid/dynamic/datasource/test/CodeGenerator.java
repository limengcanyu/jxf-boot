package org.asura.mybatisplus.druid.dynamic.datasource.test;

import com.baomidou.mybatisplus.generator.FastAutoGenerator;
import com.baomidou.mybatisplus.generator.config.OutputFile;

import java.util.Collections;

/**
 * MyBatis-Plus 3.5 代码生成器（FastAutoGenerator + Freemarker）。
 * <p>运行前请确保 freemarker 在 classpath 上（pom 中已声明 test 依赖）。</p>
 */
public class CodeGenerator {

    public static void main(String[] args) {
        String projectPath = System.getProperty("user.dir");
        String modulePath = "/spring-boot-mybatisplus-druid-dynamic-datasource";
        String javaPath = projectPath + modulePath + "/src/main/java";
        String resourcePath = projectPath + modulePath + "/src/main/resources/mapper";

        FastAutoGenerator.create("jdbc:mysql://192.168.31.128:3306/artanis?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=UTC&characterEncoding=utf8", "root", "Gaohang321")
                .globalConfig(builder -> builder
                        .author("rock")
                        .disableOpenDir()
                        .outputDir(javaPath))
                .packageConfig(builder -> builder
                        .parent("com.spring.boot.mybatisplus.druid.dynamic.datasource")
                        .pathInfo(Collections.singletonMap(OutputFile.xml, resourcePath)))
                .strategyConfig(builder -> builder
                        .addInclude("sys_user")
                        .entityBuilder().enableLombok()
                        .controllerBuilder().enableRestStyle())
                .execute();
    }
}
