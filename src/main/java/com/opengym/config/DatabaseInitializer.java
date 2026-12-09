package com.opengym.config;

import com.opengym.mapper.ExerciseMapper;
import com.opengym.mapper.FoodCatalogMapper;
import com.opengym.mapper.FoodCatalogMapper.CatalogSeed;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import java.sql.Connection;
import java.sql.SQLException;

@Configuration
public class DatabaseInitializer {
    private static final int MYSQL_TABLE_ACCESS_DENIED = 1142;

    @Bean
    ApplicationRunner initializeDatabase(
            FoodCatalogMapper foodCatalogMapper, ExerciseMapper exerciseMapper, DataSource dataSource) {
        return args -> {
            try (var connection = dataSource.getConnection()) {
                migrateJournalOwnership(connection);
                createFoodCatalogTables(connection);
            }
            seedFoodCatalog(foodCatalogMapper);
            try (var connection = dataSource.getConnection()) {
                migrateCatalogLinks(connection);
            }
            seedExercises(exerciseMapper);
        };
    }

    private void createFoodCatalogTables(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS food_catalog (
                        id INTEGER PRIMARY KEY, name VARCHAR(120) NOT NULL, category VARCHAR(50) NOT NULL,
                        aliases VARCHAR(160) NOT NULL, density DOUBLE NOT NULL, image VARCHAR(180) NOT NULL,
                        source_description VARCHAR(400) NOT NULL)
                    """);
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS food_catalog_entries (
                        food_id BIGINT PRIMARY KEY,
                        catalog_id INTEGER NOT NULL,
                        FOREIGN KEY (food_id) REFERENCES foods(id) ON DELETE CASCADE,
                        FOREIGN KEY (catalog_id) REFERENCES food_catalog(id))
                    """);
        }
    }

    private void migrateCatalogLinks(Connection connection) throws SQLException {
        try (var statement = connection.createStatement()) {
            try (var columns = statement.executeQuery("""
                    SELECT 1 FROM information_schema.columns
                    WHERE table_schema=DATABASE() AND table_name='foods' AND column_name='catalog_id'
                    """)) {
                if (!columns.next()) return;
            }
            statement.executeUpdate("""
                    INSERT INTO food_catalog_entries(food_id,catalog_id)
                    SELECT f.id,f.catalog_id FROM foods f LEFT JOIN food_catalog_entries e ON e.food_id=f.id
                    WHERE f.catalog_id IS NOT NULL AND e.food_id IS NULL
                    ON DUPLICATE KEY UPDATE catalog_id=food_catalog_entries.catalog_id
                    """);
        }
    }

    private void seedFoodCatalog(FoodCatalogMapper mapper) throws IOException {
        try (var reader = seedReader("food-catalog.tsv")) {
            var seeds = reader.lines().map(line -> {
                var fields = line.split("\\t", -1);
                return new CatalogSeed(
                        Integer.parseInt(fields[0]), fields[1], fields[2], fields[3],
                        Double.parseDouble(fields[4]), fields[5], fields[6]);
            }).toList();
            if (!seeds.isEmpty()) mapper.upsertSeeds(seeds);
        }
    }

    private void seedExercises(ExerciseMapper mapper) throws IOException {
        try (var reader = seedReader("exercises.tsv")) {
            for (String line; (line = reader.readLine()) != null; ) {
                var fields = line.split("\\t", -1);
                mapper.insertSeed(fields[0], fields[1], fields[2], fields[3], fields[4], fields[5], fields[6]);
            }
        }
    }

    private BufferedReader seedReader(String resource) throws IOException {
        return new BufferedReader(new InputStreamReader(
                new ClassPathResource(resource).getInputStream(), StandardCharsets.UTF_8));
    }

    private void migrateJournalOwnership(Connection connection) throws SQLException {
        // 同一数据库上的多个应用实例共用这把锁，避免启动时并发修改表结构。
        try (var statement = connection.createStatement()) {
            try (var result = statement.executeQuery("SELECT GET_LOCK('opengym:journal-ownership', 30)")) {
                if (!result.next() || result.getInt(1) != 1)
                    throw new SQLException("无法获取日志表升级锁");
            }
            try {
                if (!hasUserId(connection, "checkins")) {
                    statement.executeUpdate("""
                            ALTER TABLE checkins ADD user_id BIGINT NOT NULL DEFAULT 0,
                            DROP PRIMARY KEY, ADD PRIMARY KEY(user_id,day)
                            """);
                }
                if (!hasUserId(connection, "foods")) {
                    statement.executeUpdate("""
                            ALTER TABLE foods ADD user_id BIGINT NOT NULL DEFAULT 0, ADD INDEX(user_id,day)
                            """);
                }
                if (!hasUserId(connection, "workouts")) {
                    statement.executeUpdate("""
                            ALTER TABLE workouts ADD user_id BIGINT NOT NULL DEFAULT 0, ADD INDEX(user_id,day)
                            """);
                }
            } catch (SQLException error) {
                if (error.getErrorCode() == MYSQL_TABLE_ACCESS_DENIED) {
                    throw new IllegalStateException(
                            "日志表需要升级，但当前 MySQL 账号无权修改表结构。"
                            + "请让数据库管理员按 README「升级已有数据库」执行缺少的 ALTER TABLE 语句，再启动 OpenGym。",
                            error);
                }
                throw error;
            } finally {
                statement.executeQuery("SELECT RELEASE_LOCK('opengym:journal-ownership')").close();
            }
        }
    }

    private boolean hasUserId(Connection connection, String table) throws SQLException {
        try (var query = connection.prepareStatement("""
                SELECT 1 FROM information_schema.columns
                WHERE table_schema=DATABASE() AND table_name=? AND column_name='user_id'
                """)) {
            query.setString(1, table);
            try (var result = query.executeQuery()) {
                return result.next();
            }
        }
    }
}
