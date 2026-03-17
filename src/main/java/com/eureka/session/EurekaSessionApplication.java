package com.eureka.session;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableAsync;

import com.eureka.session.config.AppProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
@EnableAsync
public class EurekaSessionApplication {

    public static void main(String[] args) {
        SpringApplication.run(EurekaSessionApplication.class, args);
    }
}
