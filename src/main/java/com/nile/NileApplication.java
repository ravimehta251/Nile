package com.nile;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class NileApplication {
    public static void main(String[] args) {
        SpringApplication.run(NileApplication.class, args);
    }

    @Bean
    Clock appClock(@Value("${app.zone}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
