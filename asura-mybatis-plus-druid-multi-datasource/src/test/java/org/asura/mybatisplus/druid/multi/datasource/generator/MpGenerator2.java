package org.asura.mybatisplus.druid.multi.datasource.generator;

import com.baomidou.mybatisplus.generator.FastAutoGenerator;
import com.baomidou.mybatisplus.generator.config.OutputFile;

import java.util.Collections;

/**
 * MyBatis-Plus 3.5 代码生成器（FastAutoGenerator + Freemarker）。
 * <p>运行前请确保 freemarker 在 classpath 上（pom 中已声明 test 依赖）。</p>
 */
public class MpGenerator2 {

    public static void main(String[] args) {
        String projectPath = System.getProperty("user.dir");
        String modulePath = "/spring-boot-mybatisplus-druid-multi-datasource";
        String javaPath = projectPath + modulePath + "/src/main/java";
        String resourcePath = projectPath + modulePath + "/src/main/resources/mapper";

        FastAutoGenerator.create("jdbc:mysql://localhost:3306/valeera?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=UTC&characterEncoding=utf8", "root", ".Gaohang,321")
                .globalConfig(builder -> builder
                        .author("rock")
                        .disableOpenDir()
                        .outputDir(javaPath))
                .packageConfig(builder -> builder
                        .parent("com.spring.boot.mybatisplus.druid.multidatasource.valeera")
                        .pathInfo(Collections.singletonMap(OutputFile.xml, resourcePath)))
                .strategyConfig(builder -> builder
                        .addInclude("sys_order")
                        .entityBuilder().enableLombok()
                        .controllerBuilder().enableRestStyle())
                .execute();
    }
}
