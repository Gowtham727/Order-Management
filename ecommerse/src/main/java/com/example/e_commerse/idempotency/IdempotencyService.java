package com.example.e_commerse.idempotency;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Makes "place order" safe to retry. The client sends an Idempotency-Key header; per user and
 * key we keep one Redis entry:
 *
 *   (missing)        first time we see this key -> NEW, entry becomes IN_PROGRESS
 *   "IN_PROGRESS"    another request with this key is still running -> caller answers 409
 *   "<orderId>"      finished earlier -> caller returns that same order instead of creating another
 *
 * The first step is a single atomic SET NX, so two simultaneous requests with the same key cannot
 * both become NEW. The IN_PROGRESS entry has a short TTL so a crashed request cannot block the
 * key for long; the finished entry is kept for app.idempotency.ttl-hours (default 24h).
 */
@Service
public class IdempotencyService {

    public enum State { NEW, IN_PROGRESS, COMPLETED }

    public record Result(State state, String orderId) {
    }

    static final String IN_PROGRESS = "IN_PROGRESS";

    private final StringRedisTemplate redis;
    private final Duration completedTtl;
    private final Duration lockTtl;

    public IdempotencyService(StringRedisTemplate redis,
                              @Value("${app.idempotency.ttl-hours:24}") long ttlHours,
                              @Value("${app.idempotency.lock-seconds:60}") long lockSeconds) {
        this.redis = redis;
        this.completedTtl = Duration.ofHours(ttlHours);
        this.lockTtl = Duration.ofSeconds(lockSeconds);
    }

    public Result begin(String username, String key) {
        String redisKey = redisKey(username, key);

        if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(redisKey, IN_PROGRESS, lockTtl))) {
            return new Result(State.NEW, null);
        }

        String existing = redis.opsForValue().get(redisKey);
        if (existing == null) {
            // The entry expired between the two calls: try to take it once more
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(redisKey, IN_PROGRESS, lockTtl))) {
                return new Result(State.NEW, null);
            }
            return new Result(State.IN_PROGRESS, null);
        }
        if (IN_PROGRESS.equals(existing)) {
            return new Result(State.IN_PROGRESS, null);
        }
        return new Result(State.COMPLETED, existing);
    }

    /** Remember which order this key produced. */
    public void complete(String username, String key, String orderId) {
        redis.opsForValue().set(redisKey(username, key), orderId, completedTtl);
    }

    /** The request failed: free the key so the client can retry it. */
    public void abort(String username, String key) {
        redis.delete(redisKey(username, key));
    }

    private String redisKey(String username, String key) {
        return "idem:" + username + ":" + key;
    }
}
