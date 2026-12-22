package com.lendbridge.security;

import com.lendbridge.auth.AuthUser;
import com.lendbridge.config.AppProperties;
import com.lendbridge.role.RoleName;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies short lived JWT access tokens (HS256).
 * Refresh tokens are opaque random tokens handled by RefreshTokenService.
 */
@Service
public class JwtService {

    public record AccessToken(String token, long expiresInSeconds) {
    }

    public record TokenClaims(Long userId, RoleName role, String email) {
    }

    private final SecretKey key;
    private final String issuer;
    private final long accessTtlSeconds;

    public JwtService(AppProperties properties) {
        String secret = properties.getSecurity().getJwtSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be configured with at least 32 bytes of entropy");
        }
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.issuer = properties.getSecurity().getJwtIssuer();
        this.accessTtlSeconds = properties.getSecurity().getAccessTokenMinutes() * 60L;
    }

    public AccessToken generate(AuthUser user) {
        Instant now = Instant.now();
        Instant expiry = now.plus(accessTtlSeconds, ChronoUnit.SECONDS);
        String token = Jwts.builder()
                .issuer(issuer)
                .subject(String.valueOf(user.id()))
                .claim("role", user.role().name())
                .claim("email", user.email())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .id(UUID.randomUUID().toString())
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new AccessToken(token, accessTtlSeconds);
    }

    /**
     * @throws JwtException if the token is malformed, tampered with or expired
     */
    public TokenClaims parse(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(issuer)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        try {
            Long userId = Long.valueOf(claims.getSubject());
            RoleName role = RoleName.valueOf(claims.get("role", String.class));
            return new TokenClaims(userId, role, claims.get("email", String.class));
        } catch (RuntimeException ex) {
            throw new JwtException("Invalid token claims");
        }
    }

    public long getAccessTtlSeconds() {
        return accessTtlSeconds;
    }
}
