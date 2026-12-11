package com.ureclive.urec_live_backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import com.ureclive.urec_live_backend.entity.User;
import com.ureclive.urec_live_backend.repository.UserRepository;
import java.util.Map;
import java.util.function.Function;

@Component
public class JwtUtil {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Value("${jwt.expiration}")
    private long jwtExpirationMs;

    @Value("${jwt.refreshExpiration}")
    private long refreshTokenExpirationMs;

    private final UserRepository users;

    public JwtUtil(UserRepository users) {
        this.users = users;
    }

    public String generateToken(UserDetails userDetails, long accountId) {
        return createToken(Map.of("account_id", accountId), userDetails.getUsername(), jwtExpirationMs);
    }

    public String generateRefreshToken(UserDetails userDetails, long accountId) {
        return createToken(Map.of("account_id", accountId), userDetails.getUsername(), refreshTokenExpirationMs);
    }

    private String createToken(Map<String, Object> claims, String subject, long expirationTime) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationTime);

        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));

        return Jwts.builder()
            .claims(claims)
            .subject(subject)
            .issuedAt(now)
            .expiration(expiryDate)
            .signWith(key, SignatureAlgorithm.HS512)
            .compact();
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public Date extractExpiration(String token) {
        return extractClaim(token, Claims::getExpiration);
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    private Claims extractAllClaims(String token) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        return Jwts.parser()
            .verifyWith(key)
            .build()
            .parseSignedClaims(token)
            .getPayload();
    }

    public User authenticatedAccount(String token) {
        Claims claims = extractAllClaims(token);
        User user = users.findByUsername(claims.getSubject()).orElseThrow();
        Number accountId = claims.get("account_id", Number.class);
        if (accountId != null ? accountId.longValue() != user.getId()
                : user.getCreatedAt() == null || claims.getIssuedAt() == null
                || claims.getIssuedAt().toInstant().isBefore(user.getCreatedAt())) {
            throw new IllegalArgumentException("Token belongs to a different account");
        }
        return user;
    }

    public Boolean validateToken(String token) {
        try {
            authenticatedAccount(token);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
