package com.example.e_commerse.idempotency;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class IdempotencyServiceTest {

    @Mock
    StringRedisTemplate redis;
    @Mock
    ValueOperations<String, String> ops;

    private IdempotencyService service;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(ops);
        service = new IdempotencyService(redis, 24, 60);
    }

    @Test
    void begin_firstTimeForAKey_isNew_andTakesAShortLivedLock() {
        when(ops.setIfAbsent("idem:alice:k1", "IN_PROGRESS", Duration.ofSeconds(60))).thenReturn(true);

        IdempotencyService.Result result = service.begin("alice", "k1");

        assertEquals(IdempotencyService.State.NEW, result.state());
        assertNull(result.orderId());
    }

    @Test
    void begin_whileFirstRequestIsRunning_isInProgress() {
        when(ops.setIfAbsent(any(String.class), any(String.class), any(Duration.class))).thenReturn(false);
        when(ops.get("idem:alice:k1")).thenReturn("IN_PROGRESS");

        assertEquals(IdempotencyService.State.IN_PROGRESS, service.begin("alice", "k1").state());
    }

    @Test
    void begin_afterFirstRequestFinished_returnsTheStoredOrderId() {
        when(ops.setIfAbsent(any(String.class), any(String.class), any(Duration.class))).thenReturn(false);
        when(ops.get("idem:alice:k1")).thenReturn("order-42");

        IdempotencyService.Result result = service.begin("alice", "k1");

        assertEquals(IdempotencyService.State.COMPLETED, result.state());
        assertEquals("order-42", result.orderId());
    }

    @Test
    void begin_whenEntryExpiresBetweenTheTwoCalls_triesAgainAndWins() {
        when(ops.setIfAbsent(any(String.class), any(String.class), any(Duration.class))).thenReturn(false, true);
        when(ops.get("idem:alice:k1")).thenReturn(null);

        assertEquals(IdempotencyService.State.NEW, service.begin("alice", "k1").state());
    }

    @Test
    void keysAreScopedPerUser() {
        when(ops.setIfAbsent(any(String.class), any(String.class), any(Duration.class))).thenReturn(true);

        service.begin("bob", "k1");

        verify(ops).setIfAbsent(eq("idem:bob:k1"), eq("IN_PROGRESS"), any(Duration.class));
    }

    @Test
    void complete_storesOrderIdForTheConfiguredTime() {
        service.complete("alice", "k1", "order-42");

        verify(ops).set("idem:alice:k1", "order-42", Duration.ofHours(24));
    }

    @Test
    void abort_removesTheKey() {
        service.abort("alice", "k1");

        verify(redis).delete("idem:alice:k1");
    }
}
