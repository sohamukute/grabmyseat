package com.grabmyseat.booking.room;

import com.grabmyseat.booking.capacity.CapacityGate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RScoredSortedSet;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Admission {

    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;
    private final CapacityGate capacity;

    public Admission(RedissonClient redisson, JdbcTemplate jdbc, CapacityGate capacity) {
        this.redisson = redisson;
        this.jdbc = jdbc;
        this.capacity = capacity;
    }

    public Integer position(long eventId, long userId) {
        Integer rank = room(eventId).rank(String.valueOf(userId));
        return rank == null ? null : rank + 1;
    }

    @Scheduled(fixedRate = 5_000)
    public void tick() {
        for (long eventId : jdbc.queryForList("SELECT id FROM events", Long.class)) {
            admit(eventId);
        }
    }

    private void admit(long eventId) {
        RLock lock = redisson.getLock("admission:{" + eventId + "}");
        try {
            // never unlocked on purpose: the 4.9 s lease is the admission window, so across all
            // instances only one batch goes out per tick
            if (!lock.tryLock(0, 4_900, TimeUnit.MILLISECONDS)) return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        long left = capacity.remaining(eventId);
        if (left <= 0) return;
        int batch = (int) Math.min(100, left * 2);
        for (String userId : room(eventId).pollFirst(batch)) {
            String permit = UUID.randomUUID().toString();
            redisson.getBucket(permitKey(eventId, Long.parseLong(userId)), StringCodec.INSTANCE).set(permit);
            redisson.getSet("permits:{" + eventId + "}", StringCodec.INSTANCE).add(permit);
        }
    }

    public boolean valid(long eventId, String permit) {
        return redisson.getSet("permits:{" + eventId + "}", StringCodec.INSTANCE).contains(permit);
    }

    public String storedPermit(long eventId, long userId) {
        return (String) redisson.getBucket(permitKey(eventId, userId), StringCodec.INSTANCE).get();
    }

    private RScoredSortedSet<String> room(long eventId) {
        return redisson.getScoredSortedSet("wr:{" + eventId + "}", StringCodec.INSTANCE);
    }

    private static String permitKey(long eventId, long userId) {
        return "permit:{" + eventId + "}:" + userId;
    }
}
