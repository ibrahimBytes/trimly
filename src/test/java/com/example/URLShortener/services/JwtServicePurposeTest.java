package com.example.URLShortener.services;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtServicePurposeTest {
    private static final String SIGNING_FIXTURE = "isolated-test-signing-key-only-12345678";
    private static final String ACCOUNT = "validator@example.test";
    private final JwtService jwt = new JwtService(SIGNING_FIXTURE, 60_000L);

    @Test
    void accessAndLegacyTokensRemainCompatible() {
        String access = jwt.generateToken(ACCOUNT, 8L);
        assertTrue(jwt.isTokenValid(access, ACCOUNT, 8L));
        assertTrue(jwt.isTokenValid(access, ACCOUNT));

        String oldAccess = Jwts.builder()
                .subject(ACCOUNT)
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SIGNING_FIXTURE.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertTrue(jwt.isTokenValid(oldAccess, ACCOUNT, 0L));
        assertTrue(jwt.isTokenValid(oldAccess, ACCOUNT));
    }

    @Test
    void pendingChallengeIsNotAnAccessCredential() {
        String challenge = jwt.generateTwoFactorChallengeToken(ACCOUNT, 8L);
        assertTrue(jwt.isTwoFactorChallengeToken(challenge));
        assertFalse(jwt.isTokenValid(challenge, ACCOUNT, 8L));
        assertFalse(jwt.isTokenValid(challenge, ACCOUNT));
    }
}
