package com.example.URLShortener.services;

import com.example.URLShortener.dto.AuthResponse;
import com.example.URLShortener.models.User;
import com.example.URLShortener.twofactor.TwoFactorService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Applies the same 2FA decision after either successful first factor. */
@Service
@RequiredArgsConstructor
public class FirstFactorAuthService {

    private final JwtService jwtService;
    private final TwoFactorService twoFactorService;

    public AuthResponse complete(User user) {
        if (twoFactorService.isEnabled(user)) {
            // A pending challenge is not an access token or a session.
            return AuthResponse.builder()
                    .requiresTwoFactor(true)
                    .challengeToken(twoFactorService.createLoginChallenge(user))
                    .build();
        }

        return AuthResponse.builder()
                .token(jwtService.generateToken(user.getEmail(), user.getTokenVersion()))
                .tokenType("Bearer")
                .userId(user.getId())
                .email(user.getEmail())
                .build();
    }
}
