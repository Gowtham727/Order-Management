package com.example.e_commerse.service;

import com.example.e_commerse.entity.Role;
import com.example.e_commerse.entity.User;
import com.example.e_commerse.exception.ApiException;
import com.example.e_commerse.repository.LoginRepo;
import com.example.e_commerse.security.SessionInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LoginServiceTest {

    @Mock
    LoginRepo loginRepo;
    @Mock
    RedisTemplate<String, Object> redisTemplate;
    @Mock
    ValueOperations<String, Object> valueOps;

    // low cost factor keeps the tests fast; behaviour is the same as the production encoder
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private LoginService service;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new LoginService(loginRepo, redisTemplate, encoder);
    }

    // ------------------------------------------------------------ register

    @Test
    void register_storesBcryptHash_andForcesUserRole() {
        User input = new User(null, "alice", "secret1", Role.ADMIN); // client tries to make itself admin

        service.register(input);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(loginRepo).save(saved.capture());
        assertNotEquals("secret1", saved.getValue().getPassword());
        assertTrue(encoder.matches("secret1", saved.getValue().getPassword()));
        assertEquals(Role.USER, saved.getValue().getRole());
        assertEquals("alice", saved.getValue().getUsername());
    }

    @Test
    void register_rejectsTakenUsername() {
        when(loginRepo.existsByUsername("alice")).thenReturn(true);

        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(new User(null, "alice", "secret1", null)));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        verify(loginRepo, never()).save(any(User.class));
    }

    @Test
    void register_translatesDuplicateKeyRaceIntoConflict() {
        when(loginRepo.save(any(User.class))).thenThrow(new DuplicateKeyException("duplicate"));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(new User(null, "alice", "secret1", null)));

        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
    }

    @Test
    void register_rejectsShortPassword() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(new User(null, "alice", "123", null)));

        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        verify(loginRepo, never()).save(any(User.class));
    }

    @Test
    void register_rejectsShortOrMissingUsername() {
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.register(new User(null, "ab", "secret1", null))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class,
                () -> service.register(new User(null, null, "secret1", null))).getStatus());
    }

    // -------------------------------------------------------- authenticate

    @Test
    void authenticate_acceptsCorrectPassword() {
        User stored = new User("1", "alice", encoder.encode("secret1"), Role.USER);
        when(loginRepo.findByUsername("alice")).thenReturn(Optional.of(stored));

        Optional<User> result = service.authenticate("alice", "secret1");

        assertTrue(result.isPresent());
        assertEquals("alice", result.get().getUsername());
    }

    @Test
    void authenticate_rejectsWrongPassword() {
        User stored = new User("1", "alice", encoder.encode("secret1"), Role.USER);
        when(loginRepo.findByUsername("alice")).thenReturn(Optional.of(stored));

        assertTrue(service.authenticate("alice", "nope-nope").isEmpty());
    }

    @Test
    void authenticate_rejectsUnknownUser() {
        when(loginRepo.findByUsername("ghost")).thenReturn(Optional.empty());

        assertTrue(service.authenticate("ghost", "whatever").isEmpty());
    }

    @Test
    void authenticate_rejectsNullInput() {
        assertTrue(service.authenticate(null, "x").isEmpty());
        assertTrue(service.authenticate("alice", null).isEmpty());
    }

    @Test
    void authenticate_upgradesLegacyPlainTextPasswordToHash() {
        User legacy = new User("1", "bob", "plain123", null);
        when(loginRepo.findByUsername("bob")).thenReturn(Optional.of(legacy));

        Optional<User> result = service.authenticate("bob", "plain123");

        assertTrue(result.isPresent());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(loginRepo).save(saved.capture());
        assertTrue(saved.getValue().getPassword().startsWith("$2"));
        assertTrue(encoder.matches("plain123", saved.getValue().getPassword()));
        assertEquals(Role.USER, saved.getValue().getRole());
    }

    @Test
    void authenticate_wrongPasswordOnLegacyAccountDoesNotUpgrade() {
        User legacy = new User("1", "bob", "plain123", null);
        when(loginRepo.findByUsername("bob")).thenReturn(Optional.of(legacy));

        assertTrue(service.authenticate("bob", "different").isEmpty());
        verify(loginRepo, never()).save(any(User.class));
    }

    // ------------------------------------------------------------ sessions

    @Test
    void createSession_storesRoleAndUsername_forOneHour() {
        String token = service.createSession(new User("1", "alice", "x", Role.ADMIN));

        assertNotNull(token);
        verify(valueOps).set(startsWith("session:"), eq("ADMIN:alice"), eq(60L), eq(TimeUnit.MINUTES));
    }

    @Test
    void getSession_readsRoleAndUsername() {
        when(valueOps.get("session:t1")).thenReturn("ADMIN:alice");

        Optional<SessionInfo> info = service.getSession("t1");

        assertTrue(info.isPresent());
        assertEquals("alice", info.get().username());
        assertEquals(Role.ADMIN, info.get().role());
    }

    @Test
    void getSession_keepsColonsInsideUsername() {
        when(valueOps.get("session:t1")).thenReturn("USER:a:b");

        assertEquals("a:b", service.getSession("t1").orElseThrow().username());
    }

    @Test
    void getSession_acceptsOldFormatThatOnlyHeldUsername() {
        when(valueOps.get("session:t1")).thenReturn("bob");

        SessionInfo info = service.getSession("t1").orElseThrow();

        assertEquals("bob", info.username());
        assertEquals(Role.USER, info.role());
    }

    @Test
    void getSession_emptyForUnknownBlankOrCorruptTokens() {
        when(valueOps.get("session:corrupt")).thenReturn("SUPERUSER:eve");

        assertTrue(service.getSession("unknown").isEmpty());
        assertTrue(service.getSession(null).isEmpty());
        assertTrue(service.getSession("  ").isEmpty());
        assertTrue(service.getSession("corrupt").isEmpty());
    }

    @Test
    void verifySession_reflectsWhetherSessionExists() {
        when(valueOps.get("session:good")).thenReturn("USER:alice");

        assertTrue(service.verifySession("good"));
        assertFalse(service.verifySession("bad"));
        assertFalse(service.verifySession(null));
    }

    @Test
    void destroySession_deletesTheRedisKey() {
        service.destroySession("t1");

        verify(redisTemplate).delete("session:t1");
    }

    @Test
    void destroySession_ignoresNullToken() {
        service.destroySession(null);

        verify(redisTemplate, never()).delete(any(String.class));
    }
}
