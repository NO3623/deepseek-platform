package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.portal.ArchiveService;
import com.dsh.platform.portal.PortalDtos;
import com.dsh.platform.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/archives")
@RequiredArgsConstructor
public class ArchiveController {

    private final ArchiveService archiveService;
    private final AuditService auditService;

    @PostMapping
    public ResponseEntity<PortalDtos.ArchiveDetail> create(@RequestBody PortalDtos.ArchiveCreateRequest body,
                                                           HttpServletRequest request) {
        PortalDtos.ArchiveDetail created = archiveService.create(CurrentUser.id(), body);
        auditService.log(CurrentUser.id(), "archive.create", created.summary().id().toString(),
                created.summary().name(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public PortalDtos.ArchivePage list(@RequestParam(required = false) UUID workflowId,
                                       @RequestParam(required = false) String q,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "12") int size) {
        return archiveService.list(CurrentUser.id(), workflowId, q, page, size);
    }

    @GetMapping("/{id}")
    public PortalDtos.ArchiveDetail get(@PathVariable UUID id) {
        return archiveService.get(CurrentUser.id(), id);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable UUID id, HttpServletRequest request) {
        archiveService.delete(CurrentUser.id(), id);
        auditService.log(CurrentUser.id(), "archive.delete", id.toString(), null, request);
        return Map.of("ok", true);
    }
}
