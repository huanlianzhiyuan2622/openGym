package com.opengym.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

/** 封装短信网关调用和本地开发环境的验证码输出。 */
@Component
public class SmsSender {
    private final URI endpoint;
    private final RestClient client;
    private final boolean logCodes;

    public SmsSender(@Value("${opengym.auth.sms.webhook-url:}") String url,
                     @Value("${opengym.auth.sms.webhook-token:}") String token,
                     @Value("${opengym.auth.sms.log-codes:false}") boolean logCodes) {
        endpoint = url.isBlank() ? null : URI.create(url);
        if (endpoint != null && (!"https".equalsIgnoreCase(endpoint.getScheme())
                || endpoint.getHost() == null || endpoint.getUserInfo() != null || token.isBlank())) {
            throw new IllegalArgumentException("短信网关需要 HTTPS 地址和访问令牌");
        }
        this.logCodes = logCodes;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory)
                .defaultHeaders(headers -> {
                    if (endpoint != null) headers.setBearerAuth(token);
                }).build();
    }

    /** 检查短信网关或本地验证码日志是否已启用。 */
    public void requireConfigured() {
        if (endpoint == null && !logCodes)
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "短信服务尚未配置");
    }

    /** 通过短信网关发送验证码，按本地开发配置也可将验证码写入日志。 */
    public void send(String phone, String code) {
        // 仅在没有网关且显式启用开发日志时输出验证码。
        if (endpoint == null && logCodes) {
            LoggerFactory.getLogger(SmsSender.class).info("本地开发验证码，尾号 {}：{}",
                    phone.substring(phone.length() - 4), code);
            return;
        }
        try {
            var response = client.post().uri(endpoint).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("phone", phone, "code", code)).retrieve().toBodilessEntity();
            if (!response.getStatusCode().is2xxSuccessful())
                throw new ResponseStatusException(BAD_GATEWAY, "短信发送失败，请稍后重试");
        } catch (RestClientException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "短信发送失败，请稍后重试");
        }
    }
}
