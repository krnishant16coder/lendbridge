package com.lendbridge;

import com.lendbridge.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class LendBridgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(LendBridgeApplication.class, args);
    }
}
