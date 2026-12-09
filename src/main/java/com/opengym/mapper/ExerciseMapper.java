package com.opengym.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ExerciseMapper {
    /** 写入预置训练动作，保留数据库中已有的同名动作。 */
    @Insert("""
            INSERT INTO exercises(name,area,gear,kind,posture,steps,mistakes)
            VALUES(#{name},#{area},#{gear},#{kind},#{posture},#{steps},#{mistakes})
            ON DUPLICATE KEY UPDATE name=exercises.name
            """)
    void insertSeed(
            @Param("name") String name, @Param("area") String area, @Param("gear") String gear,
            @Param("kind") String kind, @Param("posture") String posture, @Param("steps") String steps,
            @Param("mistakes") String mistakes);
}
