package com.opengym;

import java.time.LocalDate;
import java.util.*;
import java.net.URI;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Controller
public class JournalController {
    private final JdbcTemplate db;
    private static final List<String> MEALS = List.of("早餐","午餐","晚餐","加餐");

    JournalController(JdbcTemplate db) { this.db = db; }

    @GetMapping({"/history","/library","/food","/training"})
    String screen() { return "forward:/index.html"; }

    @GetMapping("/api/day") @ResponseBody @Transactional(readOnly=true)
    Map<String,Object> day(@RequestParam LocalDate day) {
        String d = day.toString();
        var workouts = db.queryForList("SELECT * FROM workouts WHERE day=? ORDER BY id",d);
        for (var row : workouts) {
            row.put("sets", db.queryForList("SELECT reps,kg FROM sets WHERE workout=? ORDER BY seq",row.get("id")));
        }
        return Map.of("checked", db.queryForObject("SELECT count(*) FROM checkins WHERE day=?",Integer.class,d)>0,
                "foods",db.queryForList("SELECT f.id,f.day,f.meal,f.name,f.portion,f.grams,f.density,f.kcal,e.catalog_id FROM foods f LEFT JOIN food_catalog_entries e ON e.food_id=f.id WHERE f.day=? ORDER BY f.id",d),"workouts",workouts);
    }

    @GetMapping("/api/library") @ResponseBody
    List<Map<String,Object>> library() {
        return db.queryForList("SELECT * FROM exercises ORDER BY id");
    }

    @GetMapping("/api/history") @ResponseBody
    Map<String,Object> history(@RequestParam LocalDate day) {
        LocalDate first = day.withDayOfMonth(1);
        LocalDate monday = day.minusDays(day.getDayOfWeek().getValue()-1);
        String start = Collections.min(List.of(first,monday)).toString();
        String end = Collections.max(List.of(first.plusMonths(1).minusDays(1),monday.plusDays(6))).toString();
        return Map.of("checked",db.queryForList("SELECT day FROM checkins WHERE day BETWEEN ? AND ?",String.class,start,end),
                "trained",db.queryForList("SELECT DISTINCT day FROM workouts WHERE day BETWEEN ? AND ?",String.class,start,end),
                "energy",db.queryForList("SELECT day,SUM(kcal) AS kcal FROM foods WHERE day BETWEEN ? AND ? GROUP BY day",start,end));
    }

    @PostMapping({"/check","/food/save","/food/delete","/training/save","/training/delete"})
    @Transactional
    String write(HttpServletRequest request, @RequestParam LocalDate day, @RequestParam MultiValueMap<String,String> p) {
        String origin = request.getHeader("Origin");
        if (origin != null && !request.getHeader("Host").equalsIgnoreCase(URI.create(origin).getAuthority()))
            throw new ResponseStatusException(FORBIDDEN);
        String d = day.toString();
        String id = p.getFirst("id");
        switch (request.getServletPath()) {
            case "/check" -> {
                if ("1".equals(p.getFirst("value"))) db.update("INSERT INTO checkins VALUES(?) ON DUPLICATE KEY UPDATE day=checkins.day",d);
                else db.update("DELETE FROM checkins WHERE day=?",d);
            }
            case "/food/delete" -> db.update("DELETE FROM foods WHERE day=? AND id=?",d,id);
            case "/training/delete" -> db.update("DELETE FROM workouts WHERE day=? AND id=?",d,id);
            case "/food/save" -> saveFood(p,d,id);
            case "/training/save" -> saveTraining(p,d,id);
            default -> throw new ResponseStatusException(NOT_FOUND);
        }
        return "redirect:/?day="+d;
    }

    private static ResponseStatusException invalid(String field) {
        return new ResponseStatusException(BAD_REQUEST,"请检查"+field);
    }

    private static double number(String raw, String field) {
        try {
            double value = Double.parseDouble(raw == null ? "" : raw);
            if (Double.isFinite(value) && value>=0 && value<=1000000) return value;
        } catch (NumberFormatException ignored) { }
        throw invalid(field);
    }

    private void saveFood(MultiValueMap<String,String> p,String day,String id) {
        String name = Objects.toString(p.getFirst("name"),"").strip();
        String meal = p.getFirst("meal");
        String portion = Objects.toString(p.getFirst("portion"),"");
        if (name.isEmpty() || name.length()>100 || meal==null || !MEALS.contains(meal)) throw invalid("食物或餐次");
        Double grams=null, density=null;
        double kcal;
        if ("按克换算".equals(p.getFirst("mode"))) {
            grams=number(p.getFirst("grams"),"克数");
            density=number(p.getFirst("density"),"每百克热量");
            kcal=Math.round(grams*density*10)/1000.0;
        } else kcal=number(p.getFirst("kcal"),"整份热量");
        if (id==null || id.isBlank())
            db.update("INSERT INTO foods(meal,name,portion,grams,density,kcal,day) VALUES(?,?,?,?,?,?,?)",meal,name,portion,grams,density,kcal,day);
        else if (db.update("UPDATE foods SET meal=?,name=?,portion=?,grams=?,density=?,kcal=? WHERE day=? AND id=?",meal,name,portion,grams,density,kcal,day,id)==0)
            throw new ResponseStatusException(NOT_FOUND);
    }

    private void saveTraining(MultiValueMap<String,String> p,String day,String id) {
        var exercises=db.queryForList("SELECT name,kind FROM exercises WHERE id=?",p.getFirst("exercise"));
        if (exercises.isEmpty()) throw invalid("动作");
        var exercise=exercises.get(0);
        boolean cardio="有氧".equals(exercise.get("kind"));
        Double minutes=cardio ? number(p.getFirst("minutes"),"时长") : null;
        if (cardio && minutes<=0) throw invalid("时长");
        if (id==null || id.isBlank()) {
            db.update("INSERT INTO workouts(day,name,minutes) VALUES(?,?,?)",day,exercise.get("name"),minutes);
            id=db.queryForObject("SELECT LAST_INSERT_ID()",String.class);
        } else {
            if (db.update("UPDATE workouts SET name=?,minutes=? WHERE day=? AND id=?",exercise.get("name"),minutes,day,id)==0)
                throw new ResponseStatusException(NOT_FOUND);
            db.update("DELETE FROM sets WHERE workout=?",id);
        }
        if (cardio) return;
        var reps=p.get("reps");
        var weights=p.get("kg");
        if (reps==null || weights==null || reps.size()!=weights.size()) throw invalid("训练组数");
        for (int i=0;i<reps.size();i++) {
            double count=number(reps.get(i),"次数");
            if (count!=Math.floor(count) || count<1 || count>100000) throw invalid("次数");
            Double kg=weights.get(i).isBlank()?null:number(weights.get(i),"重量");
            db.update("INSERT INTO sets VALUES(?,?,?,?)",id,i,(int)count,kg);
        }
    }
}
