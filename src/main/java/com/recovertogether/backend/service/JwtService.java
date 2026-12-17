package com.recovertogether.backend.service;

import com.recovertogether.backend.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Service
public class JwtService {

    private static final Logger logger = LoggerFactory.getLogger(JwtService.class);

    /**
     * HMAC-SHA256 needs at least 256 bits (32 bytes) of key material; shorter
     * secrets are brute-forceable. Validated at startup so a weak or missing
     * secret fails the boot instead of quietly signing tokens with a weak key.
     */
    @PostConstruct
    public void validateSecret() {
        int secretBytes = secret == null ? 0 : secret.getBytes(StandardCharsets.UTF_8).length;
        if (secretBytes < 32) {
            throw new IllegalStateException(
                    "jwt.secret must be at least 32 bytes (256 bits) for HMAC-SHA256; "
                            + "set JWT_SECRET to a strong random value");
        }
    }

    public enum TokenValidationResult {
        VALID,
        EXPIRED,
        INVALID
    }

    /**
     * Single-pass parse result so request filters verify the signature once and
     * resolve either immutable userId (preferred) or legacy email subject.
     */
    public record ParsedToken(TokenValidationResult status, Long userId, String subject, Date issuedAt) {
        public boolean isValid() {
            return status == TokenValidationResult.VALID;
        }
    }

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration}")
    private long expirationtime;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Issues an access token keyed by the user's immutable database ID so that
     * changing a profile email never breaks an active session.
     */
    public String generateToken(User user) {
        return generateToken(user, expirationtime);
    }

    public String generateToken(User user, long customExpirationMillis) {
        if (user == null) {
            throw new IllegalArgumentException("User is required to generate a token");
        }
        if (user.getId() == null) {
            return generateToken(user.getEmail(), customExpirationMillis);
        }
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("uid", user.getId())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + customExpirationMillis))
                .signWith(getSigningKey())
                .compact();
    }

    public String generateToken(String email) {
        return Jwts.builder()
                .subject(email)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + expirationtime))
                .signWith(getSigningKey())
                .compact();
    }

    public String generateToken(String email, long customExpirationMillis) {
        return Jwts.builder()
                .subject(email)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + customExpirationMillis))
                .signWith(getSigningKey())
                .compact();
    }

    public ParsedToken parseToken(String token) {
        try {
            Claims claims = extractAllClaims(token);
            return new ParsedToken(
                    TokenValidationResult.VALID,
                    extractUserId(claims),
                    claims.getSubject(),
                    claims.getIssuedAt()
            );
        } catch (ExpiredJwtException e) {
            logger.debug("Token expired: {}", e.getMessage());
            return new ParsedToken(TokenValidationResult.EXPIRED, null, null, null);
        } catch (Exception e) {
            logger.debug("Token invalid: {}", e.getMessage());
            return new ParsedToken(TokenValidationResult.INVALID, null, null, null);
        }
    }

    private Long extractUserId(Claims claims) {
        Object uidClaim = claims.get("uid");
        if (uidClaim instanceof Number number) {
            return number.longValue();
        }
        if (uidClaim instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    public String extractEmail(String token) {
        Claims claims = extractAllClaims(token);
        return claims.getSubject();
    }

    public Date extractIssuedAt(String token) {
        Claims claims = extractAllClaims(token);
        return claims.getIssuedAt();
    }

    public Date extractExpiration(String token) {
        Claims claims = extractAllClaims(token);
        return claims.getExpiration();
    }

    private Claims extractAllClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public TokenValidationResult validateTokenDetailed(String token) {
        return parseToken(token).status();
    }

    public boolean validateToken(String token) {
        return validateTokenDetailed(token) == TokenValidationResult.VALID;
    }
}
