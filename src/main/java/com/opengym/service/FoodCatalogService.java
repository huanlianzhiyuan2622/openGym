package com.opengym.service;

import com.opengym.dto.FoodEntryRequest;
import java.util.Map;

/** 定义食物目录检索与目录饮食记录的业务约定。 */
public interface FoodCatalogService {
    /** 按关键字和分类筛选食物目录，页码从 0 开始。 */
    Map<String, Object> search(String q, String category, int page);

    /** 从食物目录新增或编辑饮食记录，返回保存后的热量汇总。 */
    Map<String, Object> save(long userId, FoodEntryRequest entry);
}
