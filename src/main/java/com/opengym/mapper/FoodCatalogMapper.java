package com.opengym.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FoodCatalogMapper {
    String SEARCH_FILTER = """
             FROM food_catalog
             WHERE (INSTR(name,#{term})>0 OR INSTR(aliases,#{term})>0)
               AND (#{category}='' OR category=#{category})
            """;

    /** 按名称、别名和分类筛选食物，每页最多返回 12 条，并返回匹配总数和全部分类。 */
    default Map<String, Object> search(String q, String category, int page) {
        String term = q.strip();
        var items = searchItems(new Page<>(page + 1L, 12, false), term, category);
        return Map.of("items", items, "total", countMatches(term, category), "categories", categories());
    }

    /** 按图片可用性和 ID 排序，由分页插件查询当前页。 */
    @Select("SELECT *" + SEARCH_FILTER + " ORDER BY CASE WHEN image='' THEN 1 ELSE 0 END, id")
    List<Map<String, Object>> searchItems(
            IPage<?> page, @Param("term") String term, @Param("category") String category);

    /** 使用与列表相同的条件统计匹配条数。 */
    @Select("SELECT COUNT(*)" + SEARCH_FILTER)
    int countMatches(@Param("term") String term, @Param("category") String category);

    /** 查询食物目录的所有分类，供前端筛选。 */
    @Select("SELECT DISTINCT category FROM food_catalog ORDER BY category")
    List<String> categories();

    /** 按目录 ID 查询食物名称和每百克热量，用于填写饮食记录。 */
    @Select("SELECT name,density FROM food_catalog WHERE id=#{id}")
    List<Map<String, Object>> findFood(@Param("id") Integer id);

    /** 查询指定饮食记录保存时的食物名称和每百克热量，供继续编辑同一食物时使用。 */
    @Select("""
            SELECT f.name,f.density
            FROM foods f JOIN food_catalog_entries e ON e.food_id=f.id
            WHERE f.id=#{id} AND f.day=#{day} AND e.catalog_id=#{catalogId} AND f.user_id=#{userId}
            """)
    List<Map<String, Object>> findSnapshot(
            @Param("userId") long userId, @Param("id") Long id,
            @Param("day") String day, @Param("catalogId") Integer catalogId);

    /** 新增一条从食物目录选取的饮食记录，保存克重和本次摄入热量。 */
    @Insert("""
            INSERT INTO foods(user_id,day,meal,name,portion,grams,density,kcal)
            VALUES(#{userId},#{day},#{meal},#{name},'',#{grams},#{density},#{kcal})
            """)
    void insertEntry(
            @Param("userId") long userId, @Param("day") String day, @Param("meal") String meal,
            @Param("name") String name, @Param("grams") BigDecimal grams,
            @Param("density") BigDecimal density, @Param("kcal") BigDecimal kcal);

    /** 获取当前数据库连接刚生成的饮食记录 ID，用于关联食物目录。 */
    @Select("SELECT LAST_INSERT_ID()")
    Long lastFoodId();

    /** 更新用户指定日期的饮食记录，包括餐次、食物、克重和热量。 */
    @Update("""
            UPDATE foods SET meal=#{meal},name=#{name},portion='',grams=#{grams},density=#{density},kcal=#{kcal}
            WHERE user_id=#{userId} AND day=#{day} AND id=#{id}
            """)
    int updateEntry(
            @Param("userId") long userId, @Param("meal") String meal, @Param("name") String name,
            @Param("grams") BigDecimal grams, @Param("density") BigDecimal density,
            @Param("kcal") BigDecimal kcal, @Param("day") String day, @Param("id") Long id);

    /** 建立或更新饮食记录与食物目录条目的关联。 */
    @Insert("""
            INSERT INTO food_catalog_entries(food_id,catalog_id) VALUES(#{foodId},#{catalogId})
            ON DUPLICATE KEY UPDATE catalog_id=VALUES(catalog_id)
            """)
    void linkCatalog(@Param("foodId") Long foodId, @Param("catalogId") Integer catalogId);

    /** 汇总用户指定日期的全天摄入热量和指定餐次的摄入热量。 */
    @Select("""
            SELECT SUM(kcal) AS daily, SUM(CASE WHEN meal=#{meal} THEN kcal ELSE 0 END) AS subtotal
            FROM foods WHERE user_id=#{userId} AND day=#{day}
            """)
    Map<String, Object> totals(@Param("userId") long userId, @Param("meal") String meal, @Param("day") String day);

    /** 批量写入预置食物，对已有目录条目同步更新。 */
    void upsertSeeds(@Param("seeds") List<CatalogSeed> seeds);

    record CatalogSeed(
            int id,
            String name,
            String category,
            String aliases,
            double density,
            String image,
            String sourceDescription
    ) {}
}
