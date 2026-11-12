package com.dsh.platform.auth;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.config.PlatformProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AdminGuard {

    private final PlatformProperties properties;

    public void check(HttpServletRequest request) {
        String token = request.getHeader("X-Admin-Token");
        if (token == null || token.isBlank()) {
            token = request.getParameter("adminToken");
        }
        String expected = properties.getAdminToken();
        if (expected == null || expected.isBlank() || token == null || !token.equals(expected)) {
            throw ApiException.forbidden("管理令牌无效");
        }
    }
}
