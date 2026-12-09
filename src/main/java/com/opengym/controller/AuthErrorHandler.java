package com.opengym.controller;

import java.util.Map;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

/** 集中处理登录依赖的 Redis 连接异常。 */
@RestControllerAdvice
public class AuthErrorHandler {
    /** 将 Redis 连接失败转换为 HTTP 503 和可展示的提示。 */
    @ExceptionHandler(RedisConnectionFailureException.class)
    @ResponseStatus(SERVICE_UNAVAILABLE)
    Map<String, String> redisUnavailable() {
        return Map.of("message", "登录服务暂时不可用，请稍后重试");
    }
}
