package com.example.e_commerse.controller;

import com.example.e_commerse.entity.User;
import com.example.e_commerse.security.SessionAuthFilter;
import com.example.e_commerse.service.LoginService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

@RestController
@CrossOrigin(origins = "http://localhost:5173", allowCredentials = "true")
public class LoginController {

    private final LoginService loginService;

    public LoginController(LoginService loginService) {
        this.loginService = loginService;
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, String>> postuser(@RequestBody User user) {
        loginService.register(user);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("message", "Registered"));
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, String>> post_login_user(@RequestBody User user, HttpServletResponse response) {
        Optional<User> authenticated = loginService.authenticate(user.getUsername(), user.getPassword());
        if (authenticated.isEmpty()) {
            // Same JSON key the React login form already checks ("invalid"), now with a real 401
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("invalid", "username..password"));
        }

        String sessionToken = loginService.createSession(authenticated.get());

        // Send the session token to the browser as an HttpOnly cookie
        Cookie cookie = new Cookie(SessionAuthFilter.COOKIE_NAME, sessionToken);
        cookie.setHttpOnly(true);
        cookie.setPath("/");
        cookie.setMaxAge(3600);
        response.addCookie(cookie);

        return ResponseEntity.ok(Map.of(
                "message", "Login successful",
                "role", authenticated.get().getRole().name()));
    }

    @GetMapping("/verify")
    public ResponseEntity<Map<String, String>> verify(HttpServletRequest request) {
        String sessionToken = extractCookie(request, SessionAuthFilter.COOKIE_NAME);
        boolean valid = loginService.verifySession(sessionToken);

        return valid
                ? ResponseEntity.ok(Map.of("message", "Session is valid"))
                : ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Session expired or invalid"));
    }

    @PostMapping("/logout")
    public Map<String, String> logout(HttpServletRequest request, HttpServletResponse response) {
        String sessionToken = extractCookie(request, SessionAuthFilter.COOKIE_NAME);

        loginService.destroySession(sessionToken);

        Cookie cookie = new Cookie(SessionAuthFilter.COOKIE_NAME, null);
        cookie.setPath("/");
        cookie.setMaxAge(0);
        response.addCookie(cookie);

        return Map.of("message", "Logged out successfully");
    }

    private String extractCookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;

        for (Cookie cookie : request.getCookies()) {
            if (cookie.getName().equals(name)) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
