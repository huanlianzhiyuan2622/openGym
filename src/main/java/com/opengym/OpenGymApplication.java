package com.opengym;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootApplication
public class OpenGymApplication {
    public static void main(String[] args) throws IOException {
        Files.createDirectories(Path.of("data"));
        SpringApplication.run(OpenGymApplication.class, args);
    }

    @Bean
    ApplicationRunner seedExercises(JdbcTemplate db) {
        return args -> {
            try (var reader = new BufferedReader(new InputStreamReader(
                    new ClassPathResource("exercises.tsv").getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    db.update("INSERT OR IGNORE INTO exercises VALUES(?,?,?,?,?,?,?)", (Object[]) line.split("\t"));
                }
            }
        };
    }
}
