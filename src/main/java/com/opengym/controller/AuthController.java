package com.opengym.controller;

import com.opengym.config.SessionInterceptor;
import com.opengym.mapper.UserMapper.User;
import com.opengym.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.*;

import static org.springframework.http.HttpStatus.NO_CONTENT;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

/** 提供验证码、登录、会话退出和账号设置接口。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record Credentials(
            String phone,
            String code,
            String password
    ) {}

    public record Account(
            long id,
            String phone,
            boolean hasPassword,
            String trainingExperience
    ) {}

    public record TrainingPreference(
            String trainingExperience
    ) {}

    private final AuthService auth;
    private final boolean secureCookie;

    public AuthController(AuthService auth, @Value("${opengym.auth.secure-cookie:false}") boolean secureCookie) {
        this.auth = auth;
        this.secureCookie = secureCookie;
    }

    /** 发送短信登录验证码，并告知客户端再次发送前需等待的秒数。 */
    @PostMapping(path = "/sms/send", consumes = APPLICATION_JSON_VALUE)
    Map<String, Integer> send(@RequestBody Credentials body, HttpServletRequest request) {
        auth.sendCode(body.phone(), request.getRemoteAddr());
        return Map.of("retryAfterSeconds", AuthService.SMS_COOLDOWN_SECONDS);
    }

    /** 使用短信验证码登录，可按客户端要求返回 Bearer 令牌。 */
    @PostMapping(path = "/login/sms", consumes = APPLICATION_JSON_VALUE)
    Map<String, Object> sms(@RequestBody Credentials body, @RequestParam(defaultValue = "false") boolean bearer,
                            HttpServletRequest request, HttpServletResponse response) {
        return login(auth.loginWithCode(body.phone(), body.code(), request.getRemoteAddr()),
                bearer, request, response);
    }

    /** 使用手机号和密码登录，可按客户端要求返回 Bearer 令牌。 */
    @PostMapping(path = "/login/password", consumes = APPLICATION_JSON_VALUE)
    Map<String, Object> password(@RequestBody Credentials body, @RequestParam(defaultValue = "false") boolean bearer,
                                 HttpServletRequest request, HttpServletResponse response) {
        return login(auth.loginWithPassword(body.phone(), body.password(), request.getRemoteAddr()),
                bearer, request, response);
    }

    /** 返回当前登录账号信息，包括是否已设置密码和训练经验。 */
    @GetMapping("/me")
    Account me(@RequestAttribute(SessionInterceptor.USER_ID) long userId) {
        return account(auth.currentUser(userId));
    }

    /** 保存当前登录用户的训练经验选项。 */
    @PostMapping(path = "/training-experience", consumes = APPLICATION_JSON_VALUE)
    @ResponseStatus(NO_CONTENT)
    void setTrainingExperience(@RequestAttribute(SessionInterceptor.USER_ID) long userId,
                               @RequestBody TrainingPreference preference) {
        auth.setTrainingExperience(userId, preference.trainingExperience());
    }

    /** 为当前登录账号设置初始密码。 */
    @PostMapping(path = "/password", consumes = APPLICATION_JSON_VALUE)
    @ResponseStatus(NO_CONTENT)
    void setPassword(@RequestAttribute(SessionInterceptor.USER_ID) long userId, @RequestBody Credentials body) {
        auth.setInitialPassword(userId, body.password());
    }

    /** 撤销当前会话，使用 Cookie 的客户端同时收到清除 Cookie 的响应。 */
    @PostMapping("/logout")
    @ResponseStatus(NO_CONTENT)
    void logout(@RequestAttribute(SessionInterceptor.TOKEN) String token,
                HttpServletRequest request, HttpServletResponse response) {
        auth.revokeSession(token);
        if (request.getHeader(HttpHeaders.AUTHORIZATION) == null) {
            response.addHeader(HttpHeaders.SET_COOKIE, cookie("", request).maxAge(0).build().toString());
        }
    }

    /** 创建会话，并按客户端选择返回令牌或写入会话 Cookie。 */
    private Map<String, Object> login(User user, boolean bearer, HttpServletRequest request,
                                      HttpServletResponse response) {
        String previous = (String) request.getAttribute(SessionInterceptor.TOKEN);
        // 浏览器重新登录时撤销旧 Cookie 对应的会话，再发放新会话。
        if (!bearer && previous != null) auth.revokeSession(previous);
        String token = auth.createSession(user.id());
        if (bearer) return Map.of("user", account(user), "token", token);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie(token, request).build().toString());
        return Map.of("user", account(user));
    }

    /** 统一构建会话 Cookie，并根据应用配置或请求协议决定是否启用 Secure。 */
    private ResponseCookie.ResponseCookieBuilder cookie(String token, HttpServletRequest request) {
        return ResponseCookie.from(SessionInterceptor.COOKIE, token).path("/").httpOnly(true)
                .sameSite("Strict").secure(secureCookie || request.isSecure());
    }

    /** 将用户记录转换为客户端账号信息，只暴露是否已设置密码。 */
    private Account account(User user) {
        return new Account(user.id(), user.phone(), user.passwordHash() != null, user.trainingExperience());
    }
}
