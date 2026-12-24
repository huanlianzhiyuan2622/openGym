package com.opengym.mapper;

import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface UserMapper {
    record User(
            long id,
            String phone,
            String passwordHash,
            String trainingExperience
    ) {}

    String SELECT_USER = """
            SELECT u.id, u.phone, u.password_hash, p.training_experience
            FROM users u LEFT JOIN user_training_preferences p ON p.user_id = u.id
            """;

    /** 按手机号查询账号及训练偏好，用于登录时识别用户。 */
    @Select(SELECT_USER + "WHERE u.phone=#{phone}")
    @ConstructorArgs({
        @Arg(column = "id", javaType = long.class),
        @Arg(column = "phone", javaType = String.class),
        @Arg(column = "password_hash", javaType = String.class),
        @Arg(column = "training_experience", javaType = String.class)
    })
    User findByPhone(@Param("phone") String phone);

    /** 按用户 ID 查询账号及训练偏好，用于读取当前用户资料。 */
    @Select(SELECT_USER + "WHERE u.id=#{id}")
    @ConstructorArgs({
        @Arg(column = "id", javaType = long.class),
        @Arg(column = "phone", javaType = String.class),
        @Arg(column = "password_hash", javaType = String.class),
        @Arg(column = "training_experience", javaType = String.class)
    })
    User findById(@Param("id") long id);

    /** 短信登录时按手机号创建账号，手机号已存在则返回原账号。 */
    default User findOrCreate(String phone) {
        insertIfMissing(phone);
        return findByPhone(phone);
    }

    /** 插入手机号，已有同手机号的账号时保留原记录。 */
    @Insert("INSERT INTO users(phone) VALUES(#{phone}) ON DUPLICATE KEY UPDATE id=id")
    void insertIfMissing(@Param("phone") String phone);

    /** 仅在账号尚未设置密码时保存密码哈希，返回本次是否写入成功。 */
    @Update("UPDATE users SET password_hash=#{hash} WHERE id=#{id} AND password_hash IS NULL")
    boolean setInitialPassword(@Param("id") long id, @Param("hash") String hash);

    /** 保存用户选择的训练经验，已有偏好时更新原记录。 */
    @Insert("""
            INSERT INTO user_training_preferences(user_id, training_experience)
            VALUES(#{id}, #{trainingExperience})
            ON DUPLICATE KEY UPDATE training_experience=#{trainingExperience}
            """)
    void setTrainingExperience(@Param("id") long id, @Param("trainingExperience") String trainingExperience);
}
