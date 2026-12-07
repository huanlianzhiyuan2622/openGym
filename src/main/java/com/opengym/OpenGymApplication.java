package com.opengym;

import java.nio.charset.StandardCharsets;
import java.io.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootApplication
public class OpenGymApplication {
    public static void main(String[] args) {
        SpringApplication.run(OpenGymApplication.class, args);
    }

    @Bean
    ApplicationRunner seedExercises(JdbcTemplate db) {
        return args -> {
            try (var reader = new BufferedReader(new InputStreamReader(
                    new ClassPathResource("exercises.tsv").getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    db.update("INSERT INTO exercises(name,area,gear,kind,posture,steps,mistakes) VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE name=exercises.name", (Object[]) line.split("\t"));
                }
            }
        };
    }
}
