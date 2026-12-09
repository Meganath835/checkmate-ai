package com.checkmateai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class CheckmateAiApplication {

    public static void main(String[] args) {
        SpringApplication.run(CheckmateAiApplication.class, args);
    }
}
