package com.flashguard;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

/** Entry point of the FlashGuard Inventory service. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class FlashGuardApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlashGuardApplication.class, args);
    }

    /** Single source of time, so domain timestamps are UTC and tests can substitute a fixed clock. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
