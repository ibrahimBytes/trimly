package com.example.URLShortener.twofactor;

import com.example.URLShortener.dto.AuthResponse;
import com.example.URLShortener.models.User;
import com.example.URLShortener.models.UserTwoFactor;
import com.example.URLShortener.repository.UserRepository;
import com.example.URLShortener.repository.UserTwoFactorRepository;
import com.example.URLShortener.services.JwtService;
import com.example.URLShortener.twofactor.TwoFactorService.ChallengeStoreUnavailableException;
import com.example.URLShortener.twofactor.TwoFactorService.InvalidTwoFactorCodeException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TwoFactorServiceTest {

    private final UserTwoFactorRepository settings = mock(UserTwoFactorRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final TotpService totp = mock(TotpService.class);
    private final RecoveryCodeService recovery = mock(RecoveryCodeService.class);
    private final JwtService jwt = mock(JwtService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final User user = User.builder().id(7).email("validator@example.test").tokenVersion(2L).build();
    private final JwtService.TwoFactorChallenge challenge =
            new JwtService.TwoFactorChallenge(user.getEmail(), 2L, "test-id");
    private final TwoFactorService service =
            new TwoFactorService(settings, users, recovery, totp, jwt, passwords, redis);

    @Test
    @SuppressWarnings("unchecked")
    void pendingChallengeExpiresInFiveMinutesAndRedisFailureReturnsNoCredential() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(jwt.generateTwoFactorChallengeToken(user.getEmail(), 2L)).thenReturn("test-pending");
        when(jwt.parseTwoFactorChallenge("test-pending")).thenReturn(challenge);

        assertEquals("test-pending", service.createLoginChallenge(user));
        verify(values).set("2fa:challenge:test-id", "7", Duration.ofMinutes(5));

        doThrow(new RedisConnectionFailureException("offline"))
                .when(values).set("2fa:challenge:test-id", "7", Duration.ofMinutes(5));
        assertThrows(ChallengeStoreUnavailableException.class, () -> service.createLoginChallenge(user));
        verify(jwt, never()).generateToken(anyString(), anyLong());
    }

    @Test
    void verificationIssuesAccessOnlyWhenRedisAcknowledgesConsumption() {
        readyForVerification();
        when(redis.delete("2fa:challenge:test-id")).thenReturn(true, false);
        when(jwt.generateToken(user.getEmail(), 2L)).thenReturn("test-access");

        AuthResponse result = service.verifyLoginChallenge("test-pending", "123456");
        assertEquals("test-access", result.getToken());
        assertFalse(result.isRequiresTwoFactor());
        assertThrows(InvalidTwoFactorCodeException.class,
                () -> service.verifyLoginChallenge("test-pending", "123456"));
        verify(jwt, times(1)).generateToken(user.getEmail(), 2L);
    }

    @Test
    void verificationDoesNotIssueAccessWhenRedisIsUnavailable() {
        readyForVerification();
        when(redis.delete("2fa:challenge:test-id"))
                .thenThrow(new RedisConnectionFailureException("offline"));

        assertThrows(ChallengeStoreUnavailableException.class,
                () -> service.verifyLoginChallenge("test-pending", "123456"));
        verify(jwt, never()).generateToken(anyString(), anyLong());
    }

    private void readyForVerification() {
        when(jwt.parseTwoFactorChallenge("test-pending")).thenReturn(challenge);
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(settings.findByUser(user)).thenReturn(Optional.of(
                UserTwoFactor.builder().enabled(true).secret("test-fixture").build()));
        when(totp.isValidCode("test-fixture", "123456")).thenReturn(true);
    }
}
