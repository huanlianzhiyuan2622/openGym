package com.opengym;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@DependsOnDatabaseInitialization
public class FoodCatalog implements InitializingBean {
    private final JdbcTemplate db;

    public FoodCatalog(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        db.execute("""
            CREATE TABLE IF NOT EXISTS food_catalog (
                id INTEGER PRIMARY KEY, name VARCHAR(120) NOT NULL, category VARCHAR(50) NOT NULL,
                aliases VARCHAR(160) NOT NULL, density DOUBLE NOT NULL, image VARCHAR(180) NOT NULL,
                source_description VARCHAR(400) NOT NULL)
            """);
        int columns = db.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema=DATABASE() AND table_name='foods' AND column_name='catalog_id'
                """, Integer.class);
        db.execute("""
                CREATE TABLE IF NOT EXISTS food_catalog_entries (
                    food_id BIGINT PRIMARY KEY,
                    catalog_id INTEGER NOT NULL,
                    FOREIGN KEY (food_id) REFERENCES foods(id) ON DELETE CASCADE,
                    FOREIGN KEY (catalog_id) REFERENCES food_catalog(id))
                """);
        if (columns > 0) {
            db.update("""
                    INSERT INTO food_catalog_entries(food_id,catalog_id)
                    SELECT f.id,f.catalog_id FROM foods f LEFT JOIN food_catalog_entries e ON e.food_id=f.id
                    WHERE f.catalog_id IS NOT NULL AND e.food_id IS NULL
                    """);
        }
        String upsert = """
                ON DUPLICATE KEY UPDATE name=VALUES(name), category=VALUES(category),
                aliases=VALUES(aliases), density=VALUES(density), image=VALUES(image),
                source_description=VALUES(source_description)
                """;
        try (var reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("food-catalog.tsv").getInputStream(), StandardCharsets.UTF_8))) {
            List<Object[]> seeds = reader.lines().map(line -> (Object[])line.split("\t", -1)).toList();
            db.batchUpdate("INSERT INTO food_catalog(id,name,category,aliases,density,image,source_description) VALUES(?,?,?,?,?,?,?) " + upsert, seeds);
        }
    }

    @GetMapping("/api/foods")
    public Map<String,Object> search(@RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="") String category, @RequestParam(defaultValue="0") int page) {
        if (page < 0) throw invalid("页码");
        String filter = " FROM food_catalog WHERE (instr(name,?)>0 OR instr(aliases,?)>0) AND (?='' OR category=?)";
        String term = q.strip();
        var items = db.queryForList("SELECT *" + filter + " ORDER BY CASE WHEN image='' THEN 1 ELSE 0 END, id LIMIT 12 OFFSET ?",
                term, term, category, category, page * 12L);
        var total = db.queryForObject("SELECT count(*)" + filter, Integer.class, term, term, category, category);
        return Map.of("items", items, "total", total, "categories", db.queryForList("SELECT DISTINCT category FROM food_catalog ORDER BY category", String.class));
    }

    public record Entry(LocalDate day, String meal, Integer catalogId, BigDecimal grams, Long id) {}

    @PostMapping(path="/api/food-entries", consumes="application/json")
    @Transactional
    public Map<String,Object> save(@RequestBody Entry entry) {
        if (entry.day()==null || entry.meal()==null || !List.of("早餐","午餐","晚餐","加餐").contains(entry.meal())) throw invalid("日期或餐次");
        BigDecimal grams = entry.grams();
        if (grams==null || grams.signum()<=0 || grams.compareTo(BigDecimal.valueOf(1000000))>0) throw invalid("可食部分重量");
        String day = entry.day().toString();
        var foods = db.queryForList("SELECT name,density FROM food_catalog WHERE id=?",entry.catalogId());
        if (foods.isEmpty()) throw invalid("食物");
        var food = foods.get(0);
        if (entry.id()!=null) {
            var snapshot = db.queryForList("SELECT f.name,f.density FROM foods f JOIN food_catalog_entries e ON e.food_id=f.id WHERE f.id=? AND f.day=? AND e.catalog_id=?",entry.id(),day,entry.catalogId());
            if (!snapshot.isEmpty()) food = snapshot.get(0);
        }
        String name = food.get("name").toString();
        BigDecimal density = new BigDecimal(food.get("density").toString());
        BigDecimal kcal = grams.multiply(density).movePointLeft(2).setScale(3,RoundingMode.HALF_UP);
        Long foodId = entry.id();
        if (foodId==null) {
            db.update("INSERT INTO foods(day,meal,name,portion,grams,density,kcal) VALUES(?,?,?,'',?,?,?)",
                    day,entry.meal(),name,grams,density,kcal);
            foodId = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        } else if (db.update("UPDATE foods SET meal=?,name=?,portion='',grams=?,density=?,kcal=? WHERE day=? AND id=?",
                entry.meal(),name,grams,density,kcal,day,foodId)==0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        db.update("INSERT INTO food_catalog_entries(food_id,catalog_id) VALUES(?,?) ON DUPLICATE KEY UPDATE catalog_id=VALUES(catalog_id)",
                foodId, entry.catalogId());
        return db.queryForMap("SELECT SUM(kcal) AS daily, SUM(CASE WHEN meal=? THEN kcal ELSE 0 END) AS subtotal FROM foods WHERE day=?",entry.meal(),day);
    }

    private ResponseStatusException invalid(String label) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "请检查"+label);
    }
}
