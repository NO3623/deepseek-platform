package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.domain.StoredFile;
import com.dsh.platform.service.AuditService;
import com.dsh.platform.service.FileService;
import com.dsh.platform.web.dto.Dtos;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;
    private final AuditService auditService;

    @GetMapping
    public List<Dtos.FileView> list(@RequestParam(required = false) String keyword) {
        return fileService.list(CurrentUser.id(), keyword).stream().map(Dtos.FileView::of).toList();
    }

    @PostMapping
    public List<Dtos.FileView> upload(@RequestParam("file") MultipartFile[] files, HttpServletRequest request) {
        List<Dtos.FileView> uploaded = new java.util.ArrayList<>();
        for (MultipartFile file : files) {
            StoredFile stored = fileService.upload(CurrentUser.id(), file);
            uploaded.add(Dtos.FileView.of(stored));
            auditService.log(CurrentUser.id(), "file.upload", stored.getName(),
                    "size=" + stored.getSizeBytes(), request);
        }
        return uploaded;
    }

    @GetMapping("/{id}/content")
    public ResponseEntity<Resource> content(@PathVariable UUID id) {
        StoredFile stored = fileService.require(CurrentUser.id(), id);
        Resource resource = fileService.resource(CurrentUser.id(), id);
        String encoded = URLEncoder.encode(stored.getName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(stored.getMime() == null
                        ? MediaType.APPLICATION_OCTET_STREAM
                        : MediaType.parseMediaType(stored.getMime()))
                .body(resource);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable UUID id, HttpServletRequest request) {
        fileService.delete(CurrentUser.id(), id);
        auditService.log(CurrentUser.id(), "file.delete", id.toString(), null, request);
    }
}
