package com.tatkal.booking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;

/**
 * Main entry point for the Tatkal Booking System backend.
 *
 * <p>Features are organized package-by-feature: {@code user}, {@code inventory}, {@code booking},
 * with shared infrastructure under {@code common}.</p>
 */
@SpringBootApplication(exclude = { DataSourceAutoConfiguration.class })
public class TatkalApplication {


    public static void main(String[] args) {
        SpringApplication.run(TatkalApplication.class, args);
    }
}
