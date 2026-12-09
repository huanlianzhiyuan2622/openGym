package com.opengym.config;

import com.opengym.service.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@Component
public class SessionInterceptor implements HandlerInterceptor {
    public static final String COOKIE = "opengym_session";
    public static final String USER_ID = "opengym.auth.userId";
    public static final String TOKEN = "opengym.auth.token";
    private final AuthService auth;

    public SessionInterceptor(AuthService auth) {
        this.auth = auth;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        response.setHeader("Cache-Control", "no-store");
        String token = tokenFrom(request);
        if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())
                && request.getHeader("Authorization") == null) {
            checkBrowserOrigin(request);
        }
        if (token != null && token.matches("[A-Za-z0-9_-]{43}")) {
            Long userId = auth.restoreSession(token);
            if (userId != null) {
                request.setAttribute(USER_ID, userId);
                request.setAttribute(TOKEN, token);
            }
        }
        return true;
    }

    private static String tokenFrom(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null) {
            return header.regionMatches(true, 0, "Bearer ", 0, 7) ? header.substring(7) : null;
        }
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (COOKIE.equals(cookie.getName())) return cookie.getValue();
            }
        }
        return null;
    }

    private static void checkBrowserOrigin(HttpServletRequest request) {
        String site = request.getHeader("Sec-Fetch-Site");
        String origin = request.getHeader("Origin");
        String base = request.getRequestURL().toString();
        base = base.substring(0, base.length() - request.getRequestURI().length());
        if ("cross-site".equals(site) || "same-site".equals(site)
                || (origin != null && !origin.equalsIgnoreCase(base))) {
            throw new ResponseStatusException(FORBIDDEN, "请求来源无效");
        }
    }
}
