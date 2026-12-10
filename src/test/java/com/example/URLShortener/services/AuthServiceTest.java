package com.example.URLShortener.services;

import com.example.URLShortener.dto.AuthResponse;
import com.example.URLShortener.dto.ChangePasswordRequest;
import com.example.URLShortener.dto.LoginRequest;
import com.example.URLShortener.models.User;
import com.example.URLShortener.repository.UserRepository;
import com.example.URLShortener.twofactor.TwoFactorService;
import com.example.URLShortener.twofactor.TwoFactorService.ChallengeStoreUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtService jwtService;

    @Mock
    private TwoFactorService twoFactorService;

    private AuthService authService;

    private User user;

    @BeforeEach
    void setUp() {

        authService =
                new AuthService(
                        userRepository,
                        passwordEncoder,
                        jwtService,
                        new FirstFactorAuthService(jwtService, twoFactorService)
                );

        user =
                User.builder()
                        .id(1)
                        .email("test@example.com")
                        .passwordHash("old-hash")
                        .tokenVersion(5L)
                        .build();
    }

    @Test
    void passwordLoginWithoutTwoFactorKeepsTheExistingResponse() {
        LoginRequest request = validFirstFactor();
        when(jwtService.generateToken(user.getEmail(), 5L)).thenReturn("test-access");

        AuthResponse result = authService.login(request);

        assertEquals("test-access", result.getToken());
        assertEquals("Bearer", result.getTokenType());
        assertEquals(user.getEmail(), result.getEmail());
        assertEquals(user.getId(), result.getUserId());
        assertFalse(result.isRequiresTwoFactor());
        assertNull(result.getChallengeToken());
        verify(twoFactorService, never()).createLoginChallenge(any());
    }

    @Test
    void passwordLoginWithTwoFactorReturnsOnlyThePendingChallenge() {
        LoginRequest request = validFirstFactor();
        when(twoFactorService.isEnabled(user)).thenReturn(true);
        when(twoFactorService.createLoginChallenge(user)).thenReturn("test-challenge");

        AuthResponse result = authService.login(request);

        assertTrue(result.isRequiresTwoFactor());
        assertEquals("test-challenge", result.getChallengeToken());
        assertNull(result.getToken());
        assertNull(result.getTokenType());
        assertNull(result.getUserId());
        assertNull(result.getEmail());
        verifyNoInteractions(jwtService);
    }

    @Test
    void passwordLoginDoesNotIssueAccessWhenChallengeStorageIsUnavailable() {
        LoginRequest request = validFirstFactor();
        when(twoFactorService.isEnabled(user)).thenReturn(true);
        when(twoFactorService.createLoginChallenge(user)).thenThrow(
                new ChallengeStoreUnavailableException(
                        new RedisConnectionFailureException("test store unavailable")));

        assertThrows(ChallengeStoreUnavailableException.class, () -> authService.login(request));
        verifyNoInteractions(jwtService);
    }

    private LoginRequest validFirstFactor() {
        LoginRequest request = new LoginRequest();
        request.setEmail(user.getEmail());
        request.setPassword("test-password");
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("test-password", user.getPasswordHash())).thenReturn(true);
        return request;
    }

    @Test
    void changePassword_updatesPasswordAndInvalidatesTokens() {

        ChangePasswordRequest request =
                new ChangePasswordRequest();

        request.setCurrentPassword("old-password");
        request.setNewPassword("new-password");

        when(passwordEncoder.matches(
                "old-password",
                "old-hash"
        )).thenReturn(true);

        when(passwordEncoder.matches(
                "new-password",
                "old-hash"
        )).thenReturn(false);

        when(passwordEncoder.encode(
                "new-password"
        )).thenReturn("new-hash");

        authService.changePassword(
                user,
                request
        );

        assertEquals(
                "new-hash",
                user.getPasswordHash()
        );

        assertEquals(
                6L,
                user.getTokenVersion()
        );

        verify(passwordEncoder)
                .encode("new-password");

        verify(userRepository)
                .save(user);
    }

    @Test
    void changePassword_rejectsIncorrectCurrentPassword() {

        ChangePasswordRequest request =
                new ChangePasswordRequest();

        request.setCurrentPassword("wrong-password");
        request.setNewPassword("new-password");

        when(passwordEncoder.matches(
                "wrong-password",
                "old-hash"
        )).thenReturn(false);

        assertThrows(
                AuthService.InvalidCurrentPasswordException.class,
                () ->
                        authService.changePassword(
                                user,
                                request
                        )
        );

        assertEquals(
                "old-hash",
                user.getPasswordHash()
        );

        assertEquals(
                5L,
                user.getTokenVersion()
        );

        verify(passwordEncoder, never())
                .encode(any());

        verify(userRepository, never())
                .save(any());
    }

    @Test
    void changePassword_rejectsSamePassword() {

        ChangePasswordRequest request =
                new ChangePasswordRequest();

        request.setCurrentPassword("old-password");
        request.setNewPassword("old-password");

        when(passwordEncoder.matches(
                "old-password",
                "old-hash"
        )).thenReturn(true);

        assertThrows(
                AuthService.SamePasswordException.class,
                () ->
                        authService.changePassword(
                                user,
                                request
                        )
        );

        assertEquals(
                "old-hash",
                user.getPasswordHash()
        );

        assertEquals(
                5L,
                user.getTokenVersion()
        );

        verify(passwordEncoder, never())
                .encode(any());

        verify(userRepository, never())
                .save(any());
    }

    @Test
    void changePassword_doesNotGenerateOrReturnNewToken() {

        ChangePasswordRequest request =
                new ChangePasswordRequest();

        request.setCurrentPassword("old-password");
        request.setNewPassword("new-password");

        when(passwordEncoder.matches(
                "old-password",
                "old-hash"
        )).thenReturn(true);

        when(passwordEncoder.matches(
                "new-password",
                "old-hash"
        )).thenReturn(false);

        when(passwordEncoder.encode(
                "new-password"
        )).thenReturn("new-hash");

        authService.changePassword(
                user,
                request
        );

        verifyNoInteractions(jwtService);
    }

    @Test
    void changePassword_savesOnlyAfterPasswordValidationSucceeds() {

        ChangePasswordRequest request =
                new ChangePasswordRequest();

        request.setCurrentPassword("old-password");
        request.setNewPassword("new-password");

        when(passwordEncoder.matches(
                "old-password",
                "old-hash"
        )).thenReturn(true);

        when(passwordEncoder.matches(
                "new-password",
                "old-hash"
        )).thenReturn(false);

        when(passwordEncoder.encode(
                "new-password"
        )).thenReturn("new-hash");

        authService.changePassword(
                user,
                request
        );

        ArgumentCaptor<User> userCaptor =
                ArgumentCaptor.forClass(User.class);

        verify(userRepository)
                .save(userCaptor.capture());

        User savedUser =
                userCaptor.getValue();

        assertEquals(
                "new-hash",
                savedUser.getPasswordHash()
        );

        assertEquals(
                6L,
                savedUser.getTokenVersion()
        );
    }
}
