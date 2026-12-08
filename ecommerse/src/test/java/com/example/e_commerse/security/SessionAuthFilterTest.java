package com.example.e_commerse.security;

import com.example.e_commerse.entity.Role;
import com.example.e_commerse.service.LoginService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SessionAuthFilterTest {

    @Mock
    LoginService loginService;

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /** Runs the filter and returns the Authentication that the rest of the chain would see. */
    private Authentication run(MockHttpServletRequest request, AtomicBoolean chainCalled) throws Exception {
        AtomicReference<Authentication> seen = new AtomicReference<>();
        FilterChain chain = (req, res) -> {
            chainCalled.set(true);
            seen.set(SecurityContextHolder.getContext().getAuthentication());
        };
        new SessionAuthFilter(loginService).doFilter(request, new MockHttpServletResponse(), chain);
        return seen.get();
    }

    private MockHttpServletRequest requestWithCookie(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(SessionAuthFilter.COOKIE_NAME, token));
        return request;
    }

    @Test
    void validAdminSession_authenticatesRequestWithAdminRole() throws Exception {
        when(loginService.getSession("tok")).thenReturn(Optional.of(new SessionInfo("alice", Role.ADMIN)));
        AtomicBoolean chainCalled = new AtomicBoolean();

        Authentication auth = run(requestWithCookie("tok"), chainCalled);

        assertNotNull(auth);
        assertEquals("alice", auth.getName());
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
        assertTrue(chainCalled.get());
    }

    @Test
    void validUserSession_getsOnlyUserRole() throws Exception {
        when(loginService.getSession("tok")).thenReturn(Optional.of(new SessionInfo("bob", Role.USER)));

        Authentication auth = run(requestWithCookie("tok"), new AtomicBoolean());

        assertTrue(auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_USER")));
        assertFalse(auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
    }

    @Test
    void unknownOrExpiredToken_leavesRequestAnonymous_butStillContinuesTheChain() throws Exception {
        when(loginService.getSession("stale")).thenReturn(Optional.empty());
        AtomicBoolean chainCalled = new AtomicBoolean();

        Authentication auth = run(requestWithCookie("stale"), chainCalled);

        assertNull(auth);
        assertTrue(chainCalled.get());
    }

    @Test
    void requestWithoutCookies_isAnonymous() throws Exception {
        AtomicBoolean chainCalled = new AtomicBoolean();

        Authentication auth = run(new MockHttpServletRequest(), chainCalled);

        assertNull(auth);
        assertTrue(chainCalled.get());
    }
}
