package com.dsh.platform.auth;

import com.dsh.platform.domain.UserEntity;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class AuthFilter extends OncePerRequestFilter {

    private final AccessTokenService accessTokenService;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/u/")
                || path.startsWith("/api/admin/")
                || path.startsWith("/actuator/")
                || path.equals("/api/health")
                || "OPTIONS".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String raw = readToken(request);
        Optional<UserEntity> user = accessTokenService.resolve(raw);
        if (user.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"error\":\"unauthorized\",\"message\":\"访问令牌无效或已撤销\"}");
            return;
        }
        CurrentUser.set(user.get().getId(), user.get().getDisplayName());
        try {
            chain.doFilter(request, response);
        } finally {
            CurrentUser.clear();
        }
    }

    public static String readToken(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (AccessTokenService.COOKIE_NAME.equals(cookie.getName()) && cookie.getValue() != null) {
                    return cookie.getValue();
                }
            }
        }
        String header = request.getHeader("X-Platform-Token");
        if (header != null && !header.isBlank()) {
            return header.trim();
        }
        String query = request.getParameter("t");
        if (query != null && !query.isBlank()) {
            return query.trim();
        }
        return null;
    }
}
