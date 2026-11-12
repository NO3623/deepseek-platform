package com.dsh.platform.service;

import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.StoredFile;
import com.dsh.platform.repo.FileRepository;
import com.dsh.platform.runtime.DataPaths;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileService {

    private final FileRepository fileRepository;
    private final DataPaths dataPaths;

    @Transactional
    public StoredFile upload(UUID userId, MultipartFile multipart) {
        if (multipart.isEmpty()) {
            throw ApiException.badRequest("文件为空");
        }
        String safeName = sanitize(multipart.getOriginalFilename());
        StoredFile entity = new StoredFile();
        entity.setUserId(userId);
        entity.setName(safeName);
        entity.setMime(multipart.getContentType());
        entity.setSizeBytes(multipart.getSize());
        entity.setRelPath("pending");
        entity = fileRepository.saveAndFlush(entity);

        String storedName = entity.getId() + "_" + safeName;
        Path target = dataPaths.libraryDir(userId).resolve(storedName);
        try (InputStream in = multipart.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream dis = new DigestInputStream(in, digest)) {
                Files.copy(dis, target, StandardCopyOption.REPLACE_EXISTING);
            }
            entity.setSha256(HexFormat.of().formatHex(digest.digest()));
        } catch (Exception e) {
            throw new IllegalStateException("无法保存文件: " + e.getMessage(), e);
        }
        entity.setRelPath(storedName);
        return fileRepository.save(entity);
    }

    public List<StoredFile> list(UUID userId, String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return fileRepository.findByUserIdOrderByCreatedAtDesc(userId);
        }
        return fileRepository.findByUserIdAndNameContainingIgnoreCaseOrderByCreatedAtDesc(userId, keyword.trim());
    }

    public StoredFile require(UUID userId, UUID fileId) {
        return fileRepository.findByIdAndUserId(fileId, userId)
                .orElseThrow(() -> ApiException.notFound("文件不存在"));
    }

    public Resource resource(UUID userId, UUID fileId) {
        StoredFile stored = require(userId, fileId);
        Path path = dataPaths.libraryDir(userId).resolve(stored.getRelPath());
        try {
            return new UrlResource(path.toUri());
        } catch (Exception e) {
            throw ApiException.notFound("文件不存在");
        }
    }

    public Path pathOf(UUID userId, StoredFile file) {
        return dataPaths.libraryDir(userId).resolve(file.getRelPath());
    }

    @Transactional
    public void delete(UUID userId, UUID fileId) {
        StoredFile stored = require(userId, fileId);
        try {
            Files.deleteIfExists(pathOf(userId, stored));
        } catch (IOException ignored) {
        }
        fileRepository.delete(stored);
    }

    private String sanitize(String name) {
        String value = name == null || name.isBlank() ? "file" : name;
        value = value.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        if (slash >= 0) {
            value = value.substring(slash + 1);
        }
        value = value.replaceAll("[\\p{Cntrl}]", "").trim();
        if (value.isBlank() || value.equals(".") || value.equals("..")) {
            value = "file";
        }
        return value.length() > 180 ? value.substring(value.length() - 180) : value;
    }
}
