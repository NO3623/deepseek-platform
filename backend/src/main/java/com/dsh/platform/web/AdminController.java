package com.dsh.platform.web;

import com.dsh.platform.auth.AdminGuard;
import com.dsh.platform.domain.ChatSession;
import com.dsh.platform.domain.SessionStatus;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.portal.LlmUsageDtos;
import com.dsh.platform.portal.LlmUsageService;
import com.dsh.platform.repo.AuditLogRepository;
import com.dsh.platform.repo.SessionRepository;
import com.dsh.platform.repo.UserRepository;
import com.dsh.platform.service.AccountService;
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
    private final AuditService auditService;
    private final com.dsh.platform.service.LlmProxyAdminClient llmProxyAdminClient;
    private final LlmUsageService llmUsageService;
    private final AccountService accountService;

    @GetMapping("/users")
    public List<Map<String, Object>> users(HttpServletRequest request) {
        adminGuard.check(request);
        List<Map<String, Object>> result = new ArrayList<>();
        Map<UUID, Long> tokenUsage30d = llmUsageService.totalsByUserForLast30Days();
        for (UserEntity user : userService.list()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("user", Dtos.UserView.of(user));
            row.put("sessions", sessionRepository.findByUserIdOrderByLastActiveAtDesc(user.getId()).size());
            row.put("tokenUsage30d", tokenUsage30d.getOrDefault(user.getId(), 0L));
            result.add(row);
        }
        return result;
    }

    @PostMapping("/users")
    public Dtos.UserCreated createUser(@RequestBody Dtos.CreateUserRequest body, HttpServletRequest request) {
        adminGuard.check(request);
        AccountService.IssuedCredentials issued =
                accountService.create(body.displayName(), body.username(), body.maxConcurrent());
        UserEntity user = issued.user();
        auditService.log(null, "admin.user.create", user.getId().toString(),
                user.getUsername(), request);
        return new Dtos.UserCreated(Dtos.UserView.of(user), issued.temporaryPassword());
    }

    @PutMapping("/users/{id}/credentials")
    public Dtos.UserCredentialsIssued resetCredentials(@PathVariable UUID id,
                                                       @RequestBody Dtos.UserCredentialsRequest body,
                                                       HttpServletRequest request) {
        adminGuard.check(request);
        AccountService.IssuedCredentials issued = accountService.resetCredentials(id, body.username());
        auditService.log(null, "admin.user.credentials.reset", id.toString(),
                issued.user().getUsername(), request);
        return new Dtos.UserCredentialsIssued(
                Dtos.UserView.of(issued.user()), issued.temporaryPassword());
    }

    @PatchMapping("/users/{id}/status")
    public Dtos.UserView setUserStatus(@PathVariable UUID id,
                                       @RequestBody Dtos.UserStatusRequest body,
                                       HttpServletRequest request) {
        adminGuard.check(request);
        UserEntity user = accountService.setStatus(id, body.status());
        auditService.log(null, "admin.user.status", id.toString(), user.getStatus(), request);
        return Dtos.UserView.of(user);
    }

    @GetMapping("/users/{id}/usage")
    public LlmUsageDtos.UserUsageTrend usage(@PathVariable UUID id,
                                             @RequestParam(defaultValue = "30") int days,
                                             HttpServletRequest request) {
        adminGuard.check(request);
        return llmUsageService.trend(id, days);
    }

    /** Called only by the trusted llm-proxy service; no prompt or completion is accepted. */
    @PostMapping("/usage")
    public Map<String, Object> recordUsage(@RequestBody LlmUsageDtos.UsageReport body,
                                           HttpServletRequest request) {
        adminGuard.check(request);
        llmUsageService.record(body);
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
