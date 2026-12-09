package com.opengym.controller;

import com.opengym.config.SessionInterceptor;
import com.opengym.service.FoodCatalogService;
import com.opengym.dto.FoodEntryRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

/** 提供食物目录搜索和目录饮食记录保存接口。 */
@RestController
public class FoodCatalogController {
    private final FoodCatalogService service;

    public FoodCatalogController(FoodCatalogService service) {
        this.service = service;
    }

    /** 按关键字和分类筛选食物目录，页码从 0 开始。 */
    @GetMapping("/api/foods")
    public Map<String, Object> search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String category,
            @RequestParam(defaultValue = "0") int page) {
        return service.search(q, category, page);
    }

    /** 从食物目录新增或编辑饮食记录，返回保存后的热量汇总。 */
    @PostMapping(path = "/api/food-entries", consumes = "application/json")
    public Map<String, Object> save(
            @RequestAttribute(SessionInterceptor.USER_ID) long userId,
            @RequestBody FoodEntryRequest entry) {
        return service.save(userId, entry);
    }
}
