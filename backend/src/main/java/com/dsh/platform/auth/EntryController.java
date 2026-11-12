package com.dsh.platform.auth;

import com.dsh.platform.domain.UserEntity;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Optional;

@RestController
@RequiredArgsConstructor
public class EntryController {

    private final AccessTokenService accessTokenService;

    /**
     * Personal entry link. Validates the token, stores it in an HttpOnly cookie and
     * redirects to the clean application URL so the token never stays in the address bar.
     */
    @GetMapping("/u/{token}")
    public ResponseEntity<Void> enter(@PathVariable String token, HttpServletResponse response) {
        Optional<UserEntity> user = accessTokenService.resolve(token);
        if (user.isEmpty()) {
            return ResponseEntity.status(401).build();
        }
        Cookie cookie = new Cookie(AccessTokenService.COOKIE_NAME, token);
        cookie.setHttpOnly(true);
        cookie.setPath("/");
        cookie.setMaxAge((int) Duration.ofDays(30).toSeconds());
        cookie.setAttribute("SameSite", "Lax");
        response.addCookie(cookie);
        return ResponseEntity.status(302).header(HttpHeaders.LOCATION, "/").build();
    }
}
