package com.opengym.service.impl;

import com.opengym.mapper.UserMapper;
import com.opengym.mapper.UserMapper.User;
import com.opengym.service.AuthService;
import com.opengym.service.SmsSender;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

/** 使用 Redis 管理验证码、限流和会话，通过用户表及 BCrypt 处理账号登录。 */
@Service
public class AuthServiceImpl implements AuthService {
    private static final Duration SESSION_IDLE = Duration.ofMinutes(30);
    private static final Duration CODE_LIFETIME = Duration.ofMinutes(5);
    private static final String PREFIX = "opengym:auth:";
    // 计数首次增加时设置过期时间，后续请求沿用同一限流窗口。
    private static final RedisScript<Long> RATE_LIMIT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return count
            """, Long.class);
    // 原子校验验证码。校验成功即删除，失败时扣减剩余次数并保留原过期时间。
    private static final RedisScript<Long> VERIFY_SMS = RedisScript.of("""
            local challenge = redis.call('GET', KEYS[1])
            if not challenge then return 0 end
            if string.sub(challenge, 1, 6) == ARGV[1] then
                redis.call('DEL', KEYS[1])
                return 1
            end
            local remaining = tonumber(string.sub(challenge, 7, 7)) - 1
            if remaining <= 0 then
                redis.call('DEL', KEYS[1])
            else
                redis.call('SET', KEYS[1], string.sub(challenge, 1, 6) .. remaining ..
                           string.sub(challenge, 8), 'KEEPTTL')
            end
            return 0
            """, Long.class);
    // 发送失败时只删除与本次请求标识匹配的验证码，避免误删后续请求生成的验证码。
    private static final RedisScript<Long> DISCARD_SMS = RedisScript.of("""
            local challenge = redis.call('GET', KEYS[1])
            if challenge and string.sub(challenge, 8) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final UserMapper userMapper;
    private final SmsSender sms;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final String dummyHash = passwords.encode("unused-account-password");

    public AuthServiceImpl(StringRedisTemplate redis, UserMapper userMapper, SmsSender sms) {
        this.redis = redis;
        this.userMapper = userMapper;
        this.sms = sms;
    }

    /** 验证手机号并检查发送频率，生成并发送一次性登录验证码。 */
    @Override
    public void sendCode(String rawPhone, String ip) {
        String phone = normalizePhone(rawPhone);
        sms.requireConfigured();
        rateLimit("send-ip:" + ip, 20, Duration.ofHours(1));
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(PREFIX + "cooldown:" + phone, "1",
                Duration.ofSeconds(SMS_COOLDOWN_SECONDS)))) {
            throw new ResponseStatusException(TOO_MANY_REQUESTS, "请稍后再获取验证码");
        }
        rateLimit("send-phone:" + phone, 5, Duration.ofHours(1));
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        String challengeId = randomToken();
        String key = PREFIX + "code:" + phone;
        // 验证码记录依次保存六位验证码、一位剩余尝试次数和本次发送的请求标识。
        redis.opsForValue().set(key, code + "5" + challengeId, CODE_LIFETIME);
        try {
            sms.send(phone, code);
        } catch (ResponseStatusException failure) {
            redis.execute(DISCARD_SMS, List.of(key), challengeId);
            throw failure;
        }
    }

    /** 校验并消费短信验证码，首次登录时创建账号。 */
    @Override
    public User loginWithCode(String rawPhone, String code, String ip) {
        String phone = normalizePhone(rawPhone);
        if (code == null || !code.matches("[0-9]{6}"))
            throw new ResponseStatusException(BAD_REQUEST, "请输入六位验证码");
        rateLimit("code-ip:" + ip, 60, Duration.ofMinutes(15));
        if (!Long.valueOf(1).equals(redis.execute(VERIFY_SMS, List.of(PREFIX + "code:" + phone), code)))
            throw new ResponseStatusException(UNAUTHORIZED, "验证码错误或已失效");
        return userMapper.findOrCreate(phone);
    }

    /** 验证手机号和密码，登录成功后返回账号信息。 */
    @Override
    public User loginWithPassword(String rawPhone, String password, String ip) {
        String phone = normalizePhone(rawPhone);
        if (password == null || password.isEmpty() || passwordBytes(password) > 72)
            throw new ResponseStatusException(BAD_REQUEST, "请检查密码");
        rateLimit("password-ip:" + ip, 40, Duration.ofMinutes(15));
        rateLimit("password-phone:" + phone, 8, Duration.ofMinutes(15));
        User user = userMapper.findByPhone(phone);
        String hash = user == null ? null : user.passwordHash();
        // 账号不存在或未设置密码时仍执行一次 BCrypt 校验，以缩小响应的耗时差异。
        if (!passwords.matches(password, hash == null ? dummyHash : hash) || hash == null)
            throw new ResponseStatusException(UNAUTHORIZED, "手机号或密码错误");
        redis.delete(PREFIX + "password-phone:" + phone);
        return user;
    }

    /** 为当前账号设置初始密码，已设置密码时拒绝覆盖。 */
    @Override
    public void setInitialPassword(long userId, String password) {
        if (password == null || password.codePointCount(0, password.length()) < 8 || passwordBytes(password) > 72)
            throw new ResponseStatusException(BAD_REQUEST, "密码至少八个字符，最多 72 个 UTF-8 字节");
        if (!userMapper.setInitialPassword(userId, passwords.encode(password)))
            throw new ResponseStatusException(CONFLICT, "该账号已设置密码");
    }

    /** 按用户 ID 查询当前账号，账号不存在时返回未登录错误。 */
    @Override
    public User currentUser(long id) {
        User user = userMapper.findById(id);
        if (user == null) throw new ResponseStatusException(UNAUTHORIZED, "请先登录");
        return user;
    }

    /** 保存用户的训练经验选项，供训练引导使用。 */
    @Override
    public void setTrainingExperience(long id, String trainingExperience) {
        if (!"beginner".equals(trainingExperience) && !"experienced".equals(trainingExperience)
                && !"skipped".equals(trainingExperience)) {
            throw new ResponseStatusException(BAD_REQUEST, "请选择有效的训练经验选项");
        }
        currentUser(id);
        userMapper.setTrainingExperience(id, trainingExperience);
    }

    /** 创建具有空闲有效期的会话并返回令牌。 */
    @Override
    public String createSession(long userId) {
        String token = randomToken();
        redis.opsForValue().set(sessionKey(token), Long.toString(userId), SESSION_IDLE);
        return token;
    }

    /** 查询令牌对应的用户，命中时刷新空闲有效期，找不到时返回空值。 */
    @Override
    public Long restoreSession(String token) {
        String id = redis.opsForValue().getAndExpire(sessionKey(token), SESSION_IDLE);
        return id == null ? null : Long.valueOf(id);
    }

    /** 撤销指定令牌对应的会话。 */
    @Override
    public void revokeSession(String token) {
        redis.delete(sessionKey(token));
    }

    /** 在 Redis 中递增指定窗口的请求计数，超出阈值时返回限流错误。 */
    private void rateLimit(String key, int limit, Duration period) {
        Long count = redis.execute(RATE_LIMIT, List.of(PREFIX + key), Long.toString(period.toSeconds()));
        if (count == null || count > limit)
            throw new ResponseStatusException(TOO_MANY_REQUESTS, "操作过于频繁，请稍后重试");
    }

    /** 生成可安全放入 URL 的随机令牌。 */
    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 用令牌的 SHA-256 摘要生成 Redis 会话键。 */
    private static String sessionKey(String token) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
            return PREFIX + "session:" + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    /** 计算密码的 UTF-8 字节长度，供 BCrypt 输入校验使用。 */
    private static int passwordBytes(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length;
    }

    /** 将有效的中国大陆手机号统一为带 +86 的格式。 */
    private static String normalizePhone(String phone) {
        String value = phone == null ? "" : phone.strip();
        if (value.matches("1[3-9][0-9]{9}")) return "+86" + value;
        if (value.matches("\\+86" + "1[3-9][0-9]{9}")) return value;
        throw new ResponseStatusException(BAD_REQUEST, "请输入有效的中国大陆手机号");
    }
}
