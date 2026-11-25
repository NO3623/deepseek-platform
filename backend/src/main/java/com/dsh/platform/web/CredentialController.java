package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.portal.CredentialService;
import com.dsh.platform.portal.PortalDtos;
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
@RequestMapping("/api/credentials")
@RequiredArgsConstructor
public class CredentialController {

    private final CredentialService credentialService;
    private final AuditService auditService;

    @GetMapping("/llm")
    public PortalDtos.LlmCredentialView getLlm() {
        return credentialService.getLlm(CurrentUser.id());
    }

    @PutMapping("/llm")
    public PortalDtos.LlmCredentialView saveLlm(@RequestBody PortalDtos.LlmCredentialRequest body,
                                                HttpServletRequest request) {
        PortalDtos.LlmCredentialView view = credentialService.saveLlm(CurrentUser.id(), body);
        auditService.log(CurrentUser.id(), "credential.llm.save", "llm",
                view.provider() + " " + view.keyHint(), request);
        return view;
    }

    @DeleteMapping("/llm")
    public Map<String, Object> deleteLlm(HttpServletRequest request) {
        credentialService.deleteLlm(CurrentUser.id());
        auditService.log(CurrentUser.id(), "credential.llm.delete", "llm", null, request);
        return Map.of("ok", true);
    }

    @GetMapping("/ssh-keys")
    public List<PortalDtos.SshKeyView> listSshKeys() {
        return credentialService.listSshKeys(CurrentUser.id());
    }

    @PostMapping("/ssh-keys")
    public ResponseEntity<PortalDtos.SshKeyView> addSshKey(@RequestBody PortalDtos.SshKeyRequest body,
                                                           HttpServletRequest request) {
        PortalDtos.SshKeyView view = credentialService.addSshKey(CurrentUser.id(), body);
        auditService.log(CurrentUser.id(), "credential.ssh.add", view.id().toString(),
                view.name() + " " + view.fingerprint(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    @DeleteMapping("/ssh-keys/{id}")
    public Map<String, Object> deleteSshKey(@PathVariable UUID id, HttpServletRequest request) {
        credentialService.deleteSshKey(CurrentUser.id(), id);
        auditService.log(CurrentUser.id(), "credential.ssh.delete", id.toString(), null, request);
        return Map.of("ok", true);
    }
}
