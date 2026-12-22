package com.lendbridge.security;

import com.lendbridge.config.AppProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding window limiter for authentication endpoints (per client IP and endpoint).
 * For multi-instance deployments a shared store (e.g. Redis) should replace this implementation.
 */
@Component
public class AuthRateLimiter {

    private static final long WINDOW_MILLIS = 60_000L;

    private final AppProperties properties;
    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public AuthRateLimiter(AppProperties properties) {
        this.properties = properties;
    }

    public boolean tryAcquire(String key) {
        int limit = properties.getSecurity().getAuthRateLimitPerMinute();
        if (limit <= 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        long windowStart = now - WINDOW_MILLIS;
        Deque<Long> attempts = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (attempts) {
            while (!attempts.isEmpty() && attempts.peekFirst() <= windowStart) {
                attempts.pollFirst();
            }
            if (attempts.size() >= limit) {
                return false;
            }
            attempts.addLast(now);
            return true;
        }
    }

    public void reset() {
        windows.clear();
    }

    @Scheduled(fixedDelay = 300_000L)
    public void evictStaleEntries() {
        long windowStart = System.currentTimeMillis() - WINDOW_MILLIS;
        windows.entrySet().removeIf(entry -> {
            Deque<Long> attempts = entry.getValue();
            synchronized (attempts) {
                return attempts.isEmpty() || attempts.peekLast() < windowStart;
            }
        });
    }
}
