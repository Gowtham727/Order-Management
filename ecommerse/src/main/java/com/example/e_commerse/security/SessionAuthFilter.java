package com.example.e_commerse.security;

import com.example.e_commerse.service.LoginService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Reads the "sessionToken" cookie, looks the session up in Redis and, if it is valid, marks the
 * request as authenticated with ROLE_USER or ROLE_ADMIN.
 *
 * Deliberately NOT a Spring @Component: a Filter bean is also registered with the servlet
 * container and would run before Spring Security, which then clears the authentication it set.
 * SecurityConfig creates it with "new" and adds it only to the security filter chain.
 */
public class SessionAuthFilter extends OncePerRequestFilter {

    public static final String COOKIE_NAME = "sessionToken";

    private final LoginService loginService;

    public SessionAuthFilter(LoginService loginService) {
        this.loginService = loginService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Optional<SessionInfo> session = loginService.getSession(readCookie(request));
        if (session.isPresent()) {
            SessionInfo info = session.get();
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    info.username(),
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + info.role().name())));
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }

    private String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
