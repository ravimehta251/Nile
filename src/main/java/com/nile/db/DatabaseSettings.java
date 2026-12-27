package com.nile.db;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

public class DatabaseSettings implements EnvironmentPostProcessor, Ordered {
    @Override
    public int getOrder() {
        return ConfigDataEnvironmentPostProcessor.ORDER + 1;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (environment.matchesProfiles("test")) {
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String key : List.of("DB_URL", "DB_USERNAME")) {
            String value = environment.getProperty(key);
            if (value == null || value.isBlank()) {
                missing.add(key);
            }
        }
        if (!environment.containsProperty("DB_PASSWORD")) {
            missing.add("DB_PASSWORD");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Set " + String.join(", ", missing)
                    + " in the project-root .env or in the environment");
        }
    }
}
