package com.opengym.service.impl;

import com.opengym.dto.FoodEntryRequest;
import com.opengym.mapper.FoodCatalogMapper;
import com.opengym.service.AchievementEventService;
import com.opengym.service.FoodCatalogService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

/** 查询食物目录并保存目录饮食记录，按可食重量计算热量。 */
@Service
public class FoodCatalogServiceImpl implements FoodCatalogService {
    private final FoodCatalogMapper foodCatalogMapper;
    private final AchievementEventService events;

    public FoodCatalogServiceImpl(
            FoodCatalogMapper foodCatalogMapper, AchievementEventService events) {
        this.events = events;
        this.foodCatalogMapper = foodCatalogMapper;
    }

    /** 按关键字和分类筛选食物目录，页码从 0 开始。 */
    @Override
    public Map<String, Object> search(String q, String category, int page) {
        if (page < 0) throw invalid("页码");
        return foodCatalogMapper.search(q, category, page);
    }

    /** 从食物目录保存饮食记录并登记成就事件，返回最新热量汇总。 */
    @Transactional
    @Override
    public Map<String, Object> save(long userId, FoodEntryRequest entry) {
        if (entry.day() == null
                || entry.meal() == null
                || !List.of("早餐", "午餐", "晚餐", "加餐").contains(entry.meal())) throw invalid("日期或餐次");
        BigDecimal grams = entry.grams();
        if (grams == null
                || grams.signum() <= 0
                || grams.compareTo(BigDecimal.valueOf(1000000)) > 0) throw invalid("可食部分重量");
        String day = entry.day().toString();
        var foods = foodCatalogMapper.findFood(entry.catalogId());
        if (foods.isEmpty()) throw invalid("食物");
        var food = foods.get(0);
        // 编辑同一食物的记录时沿用保存时的名称和每百克热量。
        if (entry.id() != null) {
            var snapshot = foodCatalogMapper.findSnapshot(userId, entry.id(), day, entry.catalogId());
            if (!snapshot.isEmpty()) food = snapshot.get(0);
        }
        String name = food.get("name").toString();
        BigDecimal density = new BigDecimal(food.get("density").toString());
        // 将每百克热量换算为实际食用热量，并四舍五入保留三位小数。
        BigDecimal kcal =
                grams.multiply(density).movePointLeft(2).setScale(3, RoundingMode.HALF_UP);
        Long foodId = entry.id();
        if (foodId == null) {
            foodCatalogMapper.insertEntry(userId, day, entry.meal(), name, grams, density, kcal);
            foodId = foodCatalogMapper.lastFoodId();
        } else if (foodCatalogMapper.updateEntry(userId, entry.meal(), name, grams, density, kcal, day, foodId)
                == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        // 饮食记录与目录关联在同一事务中写入，随后查询该餐和当天的热量汇总。
        foodCatalogMapper.linkCatalog(foodId, entry.catalogId());
        events.food(userId, day);
        return foodCatalogMapper.totals(userId, entry.meal(), day);
    }

    /** 构造包含待检查字段的 HTTP 400 错误。 */
    private ResponseStatusException invalid(String label) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "请检查" + label);
    }
}
