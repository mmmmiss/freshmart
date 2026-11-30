package com.freshmart.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具：签发与校验。
 * <p>密钥从 application-dev.yml 的 jwt.secret 读取，长度必须 >= 32 字节（HS256 要求）。
 */
@Component
public class JwtUtil {

    private final SecretKey key;
    private final long ttlSeconds;

    public JwtUtil(@Value("${jwt.secret}") String secret,
                   @Value("${jwt.ttl-minutes:720}") long ttlMinutes) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlSeconds = ttlMinutes * 60;
    }

    /**
     * 签发 token。
     *
     * <p>role 放进 claim 而不是每个请求都查一次库：无状态 JWT 的代价是"改了角色要等 token 过期"，
     * 换来的是热路径上省一次用户查询。角色变更是运营动作，接受最长 12 小时的延迟；
     * 真要立即生效，只能缩短 ttl 或者再存一个"角色版本号"比对。
     */
    public String generate(Long userId, String phone, String role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("phone", phone)
                .claim("role", role == null || role.isBlank() ? "USER" : role)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttlSeconds * 1000))
                .signWith(key)
                .compact();
    }

    /** 解析失败（过期/伪造/格式错）直接抛 JwtException，由调用方决定忽略还是拒绝 */
    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build()
                .parseSignedClaims(token).getPayload();
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }
}
