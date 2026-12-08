package com.example.e_commerse.service;

import com.example.e_commerse.entity.Role;
import com.example.e_commerse.entity.User;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.repository.LoginRepo;
import com.example.e_commerse.security.SessionInfo;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class LoginService {

    static final String SESSION_PREFIX = "session:";
    static final long SESSION_TTL_MINUTES = 60;

    private final LoginRepo loginRepo;
    private final RedisTemplate<String, Object> redisTemplate;
    private final PasswordEncoder passwordEncoder;

    public LoginService(LoginRepo loginRepo,
                        RedisTemplate<String, Object> redisTemplate,
                        PasswordEncoder passwordEncoder) {
        this.loginRepo = loginRepo;
        this.redisTemplate = redisTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    // ---------- REGISTER ----------
    public void register(User user) {
        String username = user.getUsername() == null ? "" : user.getUsername().trim();
        String password = user.getPassword();

        if (username.length() < 3 || username.length() > 50) {
            throw ApiException.badRequest("Username must be 3-50 characters");
        }
        if (password == null || password.length() < 6) {
            throw ApiException.badRequest("Password must be at least 6 characters");
        }
        if (loginRepo.existsByUsername(username)) {
            throw ApiException.conflict("Username already taken");
        }

        // Role is always USER here, whatever the client sent. Admins are created by AdminSeeder.
        User toSave = new User(null, username, passwordEncoder.encode(password), Role.USER);
        try {
            loginRepo.save(toSave);
        } catch (DuplicateKeyException e) {
            // Lost a race with a concurrent registration of the same username
            throw ApiException.conflict("Username already taken");
        }
    }

    // ---------- LOGIN ----------
    public Optional<User> authenticate(String username, String rawPassword) {
        if (username == null || rawPassword == null) {
            return Optional.empty();
        }
        Optional<User> found = loginRepo.findByUsername(username);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        User user = found.get();
        String stored = user.getPassword();
        if (stored == null) {
            return Optional.empty();
        }

        if (isBcryptHash(stored)) {
            return passwordEncoder.matches(rawPassword, stored) ? Optional.of(user) : Optional.empty();
        }

        // Account created before hashing was added: accept the plain-text match once,
        // then replace it with a BCrypt hash so the plain text is gone from the database.
        boolean sameAsLegacy = MessageDigest.isEqual(
                stored.getBytes(StandardCharsets.UTF_8),
                rawPassword.getBytes(StandardCharsets.UTF_8));
        if (!sameAsLegacy) {
            return Optional.empty();
        }
        user.setPassword(passwordEncoder.encode(rawPassword));
        if (user.getRole() == null) {
            user.setRole(Role.USER);
        }
        loginRepo.save(user);
        return Optional.of(user);
    }

    private boolean isBcryptHash(String value) {
        return value.startsWith("$2a$") || value.startsWith("$2b$") || value.startsWith("$2y$");
    }

    // ---------- SESSIONS ----------
    // Redis value is "ROLE:username" (e.g. "ADMIN:alice"), expiring after 60 minutes.
    public String createSession(User user) {
        String sessionToken = UUID.randomUUID().toString();
        Role role = user.getRole() == null ? Role.USER : user.getRole();
        redisTemplate.opsForValue().set(
                SESSION_PREFIX + sessionToken,
                role.name() + ":" + user.getUsername(),
                SESSION_TTL_MINUTES,
                TimeUnit.MINUTES);
        return sessionToken;
    }

    public Optional<SessionInfo> getSession(String sessionToken) {
        if (sessionToken == null || sessionToken.isBlank()) {
            return Optional.empty();
        }
        Object value = redisTemplate.opsForValue().get(SESSION_PREFIX + sessionToken);
        if (!(value instanceof String text) || text.isEmpty()) {
            return Optional.empty();
        }
        int separator = text.indexOf(':');
        if (separator < 0) {
            // Session written before roles existed: it only held the username
            return Optional.of(new SessionInfo(text, Role.USER));
        }
        try {
            Role role = Role.valueOf(text.substring(0, separator));
            return Optional.of(new SessionInfo(text.substring(separator + 1), role));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public boolean verifySession(String sessionToken) {
        return getSession(sessionToken).isPresent();
    }

    // ---------- DESTROY a session on logout ----------
    public void destroySession(String sessionToken) {
        if (sessionToken != null) {
            redisTemplate.delete(SESSION_PREFIX + sessionToken);
        }
    }
}
