package com.dsh.platform.web;

import com.dsh.platform.auth.AccessTokenService;
import com.dsh.platform.auth.AdminGuard;
import com.dsh.platform.domain.AccessTokenEntity;
import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionStatus;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.AuditLogRepository;
import com.dsh.platform.repo.SessionRepository;
import com.dsh.platform.repo.UserRepository;
import com.dsh.platform.service.AuditService;
import com.dsh.platform.service.UserService;
import com.dsh.platform.web.dto.Dtos;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminGuard adminGuard;
    private final UserService userService;
    private final UserRepository userRepository;
    private final SessionRepository sessionRepository;
    private final AuditLogRepository auditLogRepository;
    private final com.dsh.platform.repo.SessionEventRepository eventRepository;
    private final AccessTokenService accessTokenService;
    private final AuditService auditService;
    private final com.dsh.platform.service.LlmProxyAdminClient llmProxyAdminClient;

    @GetMapping("/users")
    public List<Map<String, Object>> users(HttpServletRequest request) {
        adminGuard.check(request);
        List<Map<String, Object>> result = new ArrayList<>();
        for (UserEntity user : userService.list()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("user", Dtos.UserView.of(user));
            row.put("activeTokens", userService.tokens(user.getId()).stream()
                    .filter(t -> t.getRevokedAt() == null).count());
            row.put("sessions", sessionRepository.findByUserIdOrderByLastActiveAtDesc(user.getId()).size());
            result.add(row);
        }
        return result;
    }

    @PostMapping("/users")
    public Dtos.UserCreated createUser(@RequestBody Dtos.CreateUserRequest body, HttpServletRequest request) {
        adminGuard.check(request);
        UserEntity user = userService.create(body.displayName(), body.maxConcurrent());
        AccessTokenService.IssuedToken token = userService.issueToken(user.getId(), "初始访问链接");
        auditService.log(null, "admin.user.create", user.getId().toString(), user.getDisplayName(), request);
        return new Dtos.UserCreated(Dtos.UserView.of(user), token.raw(), "/u/" + token.raw());
    }

    @PostMapping("/users/{id}/tokens")
    public Map<String, Object> issueToken(@PathVariable UUID id, @RequestBody(required = false) Dtos.CreateTokenRequest body,
                                          HttpServletRequest request) {
        adminGuard.check(request);
        AccessTokenService.IssuedToken token = userService.issueToken(id,
                body == null ? null : body.label());
        auditService.log(null, "admin.token.issue", id.toString(), token.prefix(), request);
        return Map.of("id", token.id(), "token", token.raw(), "entryPath", "/u/" + token.raw());
    }

    @GetMapping("/users/{id}/tokens")
    public List<Map<String, Object>> tokens(@PathVariable UUID id, HttpServletRequest request) {
        adminGuard.check(request);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AccessTokenEntity token : userService.tokens(id)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", token.getId());
            row.put("prefix", token.getTokenPrefix());
            row.put("label", token.getLabel());
            row.put("revoked", token.getRevokedAt() != null);
            row.put("lastUsedAt", token.getLastUsedAt());
            row.put("createdAt", token.getCreatedAt());
            result.add(row);
        }
        return result;
    }

    @PostMapping("/tokens/{id}/revoke")
    public Map<String, Object> revoke(@PathVariable UUID id, HttpServletRequest request) {
        adminGuard.check(request);
        accessTokenService.revoke(id);
        auditService.log(null, "admin.token.revoke", id.toString(), null, request);
        return Map.of("ok", true);
    }

    @GetMapping("/sessions")
    public List<Map<String, Object>> sessions(HttpServletRequest request) {
        adminGuard.check(request);
        List<Map<String, Object>> result = new ArrayList<>();
        for (UserEntity user : userService.list()) {
            for (ChatSession session : sessionRepository.findByUserIdOrderByLastActiveAtDesc(user.getId())) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", session.getId());
                row.put("title", session.getTitle());
                row.put("model", session.getModel());
                row.put("status", session.getStatus().name());
                row.put("user", user.getDisplayName());
                row.put("userId", user.getId());
                row.put("lastActiveAt", session.getLastActiveAt());
                result.add(row);
            }
        }
        return result;
    }

    @GetMapping("/audit")
    public List<Map<String, Object>> audit(HttpServletRequest request) {
        adminGuard.check(request);
        List<Map<String, Object>> result = new ArrayList<>();
        auditLogRepository.findTop200ByOrderByCreatedAtDesc().forEach(log -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", log.getId());
            row.put("userId", log.getUserId());
            row.put("action", log.getAction());
            row.put("target", log.getTarget());
            row.put("detail", log.getDetail());
            row.put("ip", log.getIp());
            row.put("createdAt", log.getCreatedAt());
            result.add(row);
        });
        return result;
    }

    @GetMapping("/stats")
    public Map<String, Object> stats(HttpServletRequest request) {
        adminGuard.check(request);
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("users", userRepository.count());
        stats.put("sessions", sessionRepository.count());
        stats.put("running", sessionRepository.countByStatus(SessionStatus.RUNNING));
        stats.put("events", eventRepository.count());
        return stats;
    }

    @GetMapping("/llm")
    public Map<String, Object> llmStatus(HttpServletRequest request) {
        adminGuard.check(request);
        return llmProxyAdminClient.status();
    }

    @PostMapping("/llm")
    public Map<String, Object> llmUpdate(@RequestBody Map<String, String> body, HttpServletRequest request) {
        adminGuard.check(request);
        Map<String, Object> result = llmProxyAdminClient.update(body.get("apiKey"), body.get("upstream"));
        auditService.log(null, "admin.llm.config", "llm-proxy",
                body.get("apiKey") == null || body.get("apiKey").isBlank() ? "upstream only" : "key rotated", request);
        return result;
    }
}
