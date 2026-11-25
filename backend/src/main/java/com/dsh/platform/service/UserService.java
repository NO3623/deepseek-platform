package com.dsh.platform.service;

import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;

    public List<UserEntity> list() {
        return userRepository.findAllByOrderByCreatedAtDesc();
    }
}
