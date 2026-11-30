package com.freshmart;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 社区生鲜预售履约系统启动类。
 * <p>启动后访问：http://localhost:8080/swagger-ui.html
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.freshmart.mapper")
public class FreshMartApplication {

    public static void main(String[] args) {
        SpringApplication.run(FreshMartApplication.class, args);
    }
}
