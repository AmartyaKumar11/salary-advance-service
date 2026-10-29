package com.example.salaryadvance;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class SalaryAdvanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SalaryAdvanceApplication.class, args);
    }
}
