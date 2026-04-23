package com.grabmyseat.booking.capacity;

import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

@Component
public class CapacityGate {

    private final StringRedisTemplate redis;
    private final RedisScript<Long> reserve = RedisScript.of(new ClassPathResource("lua/reserve.lua"), Long.class);
    private final RedisScript<Long> release = RedisScript.of(new ClassPathResource("lua/release.lua"), Long.class);

    public CapacityGate(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public long reserve(long eventId, int qty) {
        return redis.execute(reserve, List.of(key(eventId)), String.valueOf(qty));
    }

    public void release(long eventId, int qty) {
        redis.execute(release, List.of(key(eventId)), String.valueOf(qty));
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
