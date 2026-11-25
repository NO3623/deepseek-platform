package com.dsh.platform.web;

import com.dsh.platform.auth.AccessTokenService;
import com.dsh.platform.auth.AuthFilter;
import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.auth.LoginAttemptLimiter;
import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.service.AccountService;
import com.dsh.platform.service.AuditService;
import com.dsh.platform.web.dto.Dtos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AccountService accountService;
    private final AccessTokenService accessTokenService;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final AuditService auditService;

    @PostMapping("/login")
    public Dtos.LoginResponse login(@RequestBody Dtos.LoginRequest body,
                                    HttpServletRequest request,
                                    HttpServletResponse response) {
        String username = body == null || body.username() == null
                ? "" : body.username().trim().toLowerCase(Locale.ROOT);
        String ip = clientIp(request);
        if (!loginAttemptLimiter.allowed(ip, username)) {
            throw ApiException.tooManyRequests("登录尝试过多，请 15 分钟后再试");
        }

        Optional<UserEntity> authenticated = body == null
                ? Optional.empty()
                : accountService.authenticate(username, body.password());
        if (authenticated.isEmpty()) {
            loginAttemptLimiter.failed(ip, username);
            throw ApiException.forbidden("用户名或密码不正确");
        }

        UserEntity user = authenticated.get();
        loginAttemptLimiter.succeeded(ip, username);
        AccessTokenService.IssuedToken session = accountService.createSession(user);
        writeSessionCookie(response, request, session.raw(), AccessTokenService.SESSION_TTL);
        auditService.log(user.getId(), "auth.login", user.getId().toString(), null, request);
        return new Dtos.LoginResponse(Dtos.UserView.of(user), user.isMustChangePassword());
    }

    @PostMapping("/change-password")
    public Dtos.UserView changePassword(@RequestBody Dtos.ChangePasswordRequest body,
                                        HttpServletRequest request) {
        if (body == null) throw ApiException.badRequest("请求内容不能为空");
        UserEntity user = accountService.changePassword(
                CurrentUser.id(), body.currentPassword(), body.newPassword());
        auditService.log(user.getId(), "auth.password.change", user.getId().toString(), null, request);
        return Dtos.UserView.of(user);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        accessTokenService.revokeRawToken(AuthFilter.readCookieToken(request));
        writeSessionCookie(response, request, "", Duration.ZERO);
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build();
    }

    private void writeSessionCookie(HttpServletResponse response, HttpServletRequest request,
                                    String value, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(AccessTokenService.COOKIE_NAME, value)
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Real-IP");
        return forwarded == null || forwarded.isBlank() ? request.getRemoteAddr() : forwarded.trim();
    }
}
