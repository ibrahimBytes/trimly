package com.example.URLShortener.services;

import com.example.URLShortener.dto.AuthResponse;
import com.example.URLShortener.models.User;
import com.example.URLShortener.repository.UserRepository;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GoogleAuthServiceTest {
    @Test
    void verifiedGoogleSignInUsesTheSharedFirstFactorGate() throws Exception {
        UserRepository users = mock(UserRepository.class);
        FirstFactorAuthService gate = mock(FirstFactorAuthService.class);
        GoogleIdTokenVerifier verifier = mock(GoogleIdTokenVerifier.class);
        GoogleIdToken token = mock(GoogleIdToken.class);
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setIssuer("https://accounts.google.com");
        payload.setSubject("google-test-subject");
        payload.setEmail("google-validator@example.test");
        payload.setEmailVerified(true);
        when(verifier.verify("offline-test-credential")).thenReturn(token);
        when(token.getPayload()).thenReturn(payload);

        User user = User.builder().id(9).email(payload.getEmail()).build();
        when(users.findByGoogleSubject(payload.getSubject())).thenReturn(Optional.of(user));
        when(users.save(user)).thenReturn(user);
        AuthResponse challenge = AuthResponse.builder()
                .requiresTwoFactor(true).challengeToken("pending-test-challenge").build();
        when(gate.complete(user)).thenReturn(challenge);

        GoogleAuthService google = new GoogleAuthService(users, gate);
        ReflectionTestUtils.setField(google, "googleClientId", "offline-client-id");
        ReflectionTestUtils.setField(google, "verifier", verifier);

        assertSame(challenge, google.authenticate("offline-test-credential"));
        verify(gate).complete(user);
    }
}
