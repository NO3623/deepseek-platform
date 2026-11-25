package com.dsh.platform.service;

import com.dsh.platform.auth.AccessTokenService;
import com.dsh.platform.auth.PasswordHasher;
import com.dsh.platform.common.ApiException;
import com.dsh.platform.domain.UserEntity;
import com.dsh.platform.repo.AccessTokenRepository;
import com.dsh.platform.repo.UserRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountServiceTest {

    @Test
    void createsAccountWithNormalizedUsernameAndOneTimePassword() {
        UserRepository users = mock(UserRepository.class);
        AccessTokenRepository tokens = mock(AccessTokenRepository.class);
        AccountService service = new AccountService(
                users, tokens, mock(AccessTokenService.class), new PasswordHasher());
        when(users.existsByUsername("alice.team")).thenReturn(false);
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AccountService.IssuedCredentials result = service.create("Alice", " Alice.Team ", 2);

        assertEquals("alice.team", result.user().getUsername());
        assertTrue(result.user().isMustChangePassword());
        assertTrue(result.temporaryPassword().length() >= 12);
        assertNotEquals(result.temporaryPassword(), result.user().getPasswordHash());
        verify(users).save(any(UserEntity.class));
    }

    @Test
    void resettingCredentialsRevokesExistingSessionsAndRequiresPasswordChange() {
        UserRepository users = mock(UserRepository.class);
        AccessTokenRepository tokens = mock(AccessTokenRepository.class);
        AccountService service = new AccountService(
                users, tokens, mock(AccessTokenService.class), new PasswordHasher());
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setDisplayName("Alice");
        user.setUsername("alice");
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(users.existsByUsernameAndIdNot("alice.new", userId)).thenReturn(false);
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        AccountService.IssuedCredentials result = service.resetCredentials(userId, "Alice.New");

        assertEquals("alice.new", result.user().getUsername());
        assertTrue(result.user().isMustChangePassword());
        verify(tokens).revokeActiveByUserId(eq(userId), any());
    }

    @Test
    void rejectsInvalidUsernames() {
        AccountService service = new AccountService(
                mock(UserRepository.class), mock(AccessTokenRepository.class),
                mock(AccessTokenService.class), new PasswordHasher());

        assertThrows(ApiException.class, () -> service.create("Test", "x", 1));
    }
}
