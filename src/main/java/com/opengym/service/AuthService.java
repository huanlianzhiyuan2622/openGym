package com.opengym.service;

import com.opengym.mapper.UserMapper.User;

/** 定义登录、账号设置与会话管理的业务约定。 */
public interface AuthService {
    int SMS_COOLDOWN_SECONDS = 60;

    /** 验证手机号并检查发送频率，生成并发送一次性登录验证码。 */
    void sendCode(String rawPhone, String ip);

    /** 校验并消费短信验证码，首次登录时创建账号。 */
    User loginWithCode(String rawPhone, String code, String ip);

    /** 验证手机号和密码，登录成功后返回账号信息。 */
    User loginWithPassword(String rawPhone, String password, String ip);

    /** 为当前账号设置初始密码，已设置密码时拒绝覆盖。 */
    void setInitialPassword(long userId, String password);

    /** 按用户 ID 查询当前账号，账号不存在时返回未登录错误。 */
    User currentUser(long id);

    /** 保存用户的训练经验选项，供训练引导使用。 */
    void setTrainingExperience(long id, String trainingExperience);

    /** 创建具有空闲有效期的会话并返回令牌。 */
    String createSession(long userId);

    /** 查询令牌对应的用户，命中时刷新空闲有效期，找不到时返回空值。 */
    Long restoreSession(String token);

    /** 撤销指定令牌对应的会话。 */
    void revokeSession(String token);
}
