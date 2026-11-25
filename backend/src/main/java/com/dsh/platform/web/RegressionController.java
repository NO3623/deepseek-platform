package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.portal.PortalDtos;
import com.dsh.platform.portal.RegressionService;
import com.dsh.platform.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/regression")
@RequiredArgsConstructor
public class RegressionController {

    private final RegressionService regressionService;
    private final AuditService auditService;

    @GetMapping("/plans")
    public List<PortalDtos.PlanView> plans() {
        return regressionService.listPlans(CurrentUser.id());
    }

    @PostMapping("/plans")
    public ResponseEntity<PortalDtos.PlanView> createPlan(@RequestBody PortalDtos.PlanRequest body,
                                                          HttpServletRequest request) {
        PortalDtos.PlanView created = regressionService.create(CurrentUser.id(), body);
        auditService.log(CurrentUser.id(), "regression.plan.create", created.id().toString(),
                created.name(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/plans/{id}")
    public PortalDtos.PlanView updatePlan(@PathVariable UUID id,
                                          @RequestBody PortalDtos.PlanRequest body,
                                          HttpServletRequest request) {
        PortalDtos.PlanView updated = regressionService.update(CurrentUser.id(), id, body);
        auditService.log(CurrentUser.id(), "regression.plan.update", id.toString(),
                updated.name(), request);
        return updated;
    }

    @DeleteMapping("/plans/{id}")
    public Map<String, Object> deletePlan(@PathVariable UUID id, HttpServletRequest request) {
        regressionService.delete(CurrentUser.id(), id);
        auditService.log(CurrentUser.id(), "regression.plan.delete", id.toString(), null, request);
        return Map.of("ok", true);
    }

    @PostMapping("/plans/{id}/run")
    public ResponseEntity<PortalDtos.RunView> runPlan(@PathVariable UUID id, HttpServletRequest request) {
        PortalDtos.RunView run = regressionService.runNow(CurrentUser.id(), id);
        auditService.log(CurrentUser.id(), "regression.plan.run", id.toString(),
                run.id().toString(), request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(run);
    }

    @GetMapping("/plans/{id}/runs")
    public List<PortalDtos.RunView> planRuns(@PathVariable UUID id) {
        return regressionService.listRuns(CurrentUser.id(), id);
    }

    @GetMapping("/runs")
    public List<PortalDtos.RunView> runs(@RequestParam(defaultValue = "50") int limit) {
        return regressionService.recentRuns(CurrentUser.id(), limit);
    }

    @GetMapping("/runs/{id}")
    public PortalDtos.RunView run(@PathVariable UUID id) {
        return regressionService.getRun(CurrentUser.id(), id);
    }
}
