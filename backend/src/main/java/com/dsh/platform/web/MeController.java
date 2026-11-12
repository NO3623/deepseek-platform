package com.dsh.platform.web;

import com.dsh.platform.auth.CurrentUser;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.UserRepository;
import com.dsh.platform.web.dto.Dtos;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MeController {

    private final UserRepository userRepository;

    @GetMapping("/me")
    public Map<String, Object> me() {
        UserEntity user = userRepository.findById(CurrentUser.id()).orElseThrow();
        return Map.of(
                "user", Dtos.UserView.of(user),
                "models", List.of(
                        Map.of("id", "deepseek-flash", "name", "DeepSeek-V4.1-Flash"),
                        Map.of("id", "deepseek-v4-pro", "name", "DeepSeek-V4-Pro")
                )
        );
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }
}
