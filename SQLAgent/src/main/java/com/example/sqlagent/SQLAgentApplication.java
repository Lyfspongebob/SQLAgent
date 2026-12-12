package com.example.sqlagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class SQLAgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(SQLAgentApplication.class, args);
    }

}
