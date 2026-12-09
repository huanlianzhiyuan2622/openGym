package com.opengym.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class AuthWebConfig implements WebMvcConfigurer {
    private static final String[] PROTECTED_SURFACE = {
            "/api/**", "/check", "/food/save", "/food/delete", "/training/save", "/training/delete", "/plans/save", "/plans/delete", "/plans/toggle", "/schedule/save", "/schedule/delete", "/schedule/toggle"
    };
    private static final String[] PUBLIC_API = {
            "/api/auth/sms/send", "/api/auth/login/sms", "/api/auth/login/password"
    };
    private final SessionInterceptor session;
    private final LoginInterceptor login;

    public AuthWebConfig(SessionInterceptor session, LoginInterceptor login) {
        this.session = session;
        this.login = login;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(session).addPathPatterns(PROTECTED_SURFACE).order(0);
        registry.addInterceptor(login).addPathPatterns(PROTECTED_SURFACE).excludePathPatterns(PUBLIC_API).order(1);
    }
}
