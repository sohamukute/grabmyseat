package com.grabmyseat.booking.capacity;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class CapacityGate {

    private final StringRedisTemplate redis;

    public CapacityGate(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean take(long eventId, int qty) {
        String key = key(eventId);
        long left = Long.parseLong(redis.opsForValue().get(key));
        if (left < qty) {
            return false;
        }
        redis.opsForValue().decrement(key, qty);
        return true;
    }

    public void giveBack(long eventId, int qty) {
        redis.opsForValue().increment(key(eventId), qty);
    }

    public long remaining(long eventId) {
        String v = redis.opsForValue().get(key(eventId));
        return v == null ? 0 : Long.parseLong(v);
    }

    public void init(long eventId, long seats) {
        redis.opsForValue().setIfAbsent(key(eventId), String.valueOf(seats));
    }

    private static String key(long eventId) {
        return "cap:{" + eventId + "}";
    }
}
