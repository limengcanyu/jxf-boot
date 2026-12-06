package org.asura.postgresql;

import com.baomidou.mybatisplus.generator.FastAutoGenerator;
import com.baomidou.mybatisplus.generator.config.OutputFile;

import java.util.Collections;

/**
 * MyBatis-Plus 3.5 代码生成器（FastAutoGenerator + Freemarker）。
 * <p>运行前请确保 freemarker 在 classpath 上（pom 中已声明 test 依赖）。</p>
 */
public class MybatisPlusCodeGenerator {

    public static void main(String[] args) {
        String projectPath = System.getProperty("user.dir");
        String modulePath = "/spring-boot-postgres";
        String javaPath = projectPath + modulePath + "/src/main/java";
        String resourcePath = projectPath + modulePath + "/src/main/resources/mapper";

        FastAutoGenerator.create("jdbc:postgresql://localhost:5432/artanis", "postgres", ".PassW0rd,321")
                .globalConfig(builder -> builder
                        .author("rock")
                        .disableOpenDir()
                        .outputDir(javaPath))
                .packageConfig(builder -> builder
                        .parent("com.spring.boot.postgres")
                        .pathInfo(Collections.singletonMap(OutputFile.xml, resourcePath)))
                .strategyConfig(builder -> builder
                        .addInclude("company")
                        .entityBuilder().enableLombok()
                        .controllerBuilder().enableRestStyle())
                .execute();
    }
}
