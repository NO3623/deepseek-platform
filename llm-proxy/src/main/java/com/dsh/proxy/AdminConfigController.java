package com.dsh.proxy;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Admin-only configuration endpoint. Only reachable from the platform backend
 * over the internal network; protected by the shared admin token as well.
 */
@RestController
@RequestMapping("/admin")
public class AdminConfigController {

    private final ProxySettings settings;
    private final String adminToken;

    public AdminConfigController(ProxySettings settings,
                                 @Value("${proxy.admin-token:}") String adminToken) {
        this.settings = settings;
        this.adminToken = adminToken;
    }

    @GetMapping("/status")
    public Map<String, Object> status(@RequestHeader(value = "X-Admin-Token", required = false) String token) {
        check(token);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("configured", settings.configured());
        body.put("upstream", settings.upstream());
        body.put("keyHint", hint(settings.apiKey()));
        return body;
    }

    @PostMapping("/config")
    public Map<String, Object> update(@RequestHeader(value = "X-Admin-Token", required = false) String token,
                                      @RequestBody ConfigRequest request) {
        check(token);
        settings.update(request.apiKey(), request.upstream());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("configured", settings.configured());
        body.put("upstream", settings.upstream());
        body.put("keyHint", hint(settings.apiKey()));
        return body;
    }

    private void check(String token) {
        if (adminToken == null || adminToken.isBlank() || !adminToken.equals(token)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "admin token invalid");
        }
    }

    private String hint(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        if (key.length() <= 8) {
            return "****";
        }
        return key.substring(0, 4) + "****" + key.substring(key.length() - 4);
    }

    public record ConfigRequest(String apiKey, String upstream) {
    }
}
