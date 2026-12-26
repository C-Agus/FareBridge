package com.farebridge;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/** Without the exclusion, Spring Boot would add an account of its own and print its password in the log (NFR-01). */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class FareBridgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(FareBridgeApplication.class, args);
    }
}
