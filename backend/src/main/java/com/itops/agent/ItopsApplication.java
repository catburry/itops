package com.itops.agent;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 应用启动类。
 */
@SpringBootApplication
@MapperScan("com.itops.agent.mapper")
public class ItopsApplication {

    public static void main(String[] args) {
        SpringApplication.run(ItopsApplication.class, args);
    }
}
