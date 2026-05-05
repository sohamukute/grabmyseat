package com.grabmyseat.booking.room;

import com.grabmyseat.booking.capacity.CapacityGate;
import java.time.Duration;
import java.util.List;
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

    private static final Duration PERMIT_TTL = Duration.ofMinutes(10);

    private final RedissonClient redisson;
    private final JdbcTemplate jdbc;
    private final CapacityGate capacity;
    private final PermitService permits;
    private final Connections connections;

    public Admission(RedissonClient redisson, JdbcTemplate jdbc, CapacityGate capacity,
                     PermitService permits, Connections connections) {
        this.redisson = redisson;
        this.jdbc = jdbc;
        this.capacity = capacity;
        this.permits = permits;
        this.connections = connections;
    }

    public Integer position(long eventId, long userId) {
        Integer rank = room(eventId).rank(String.valueOf(userId));
        return rank == null ? null : rank + 1;
    }

    @Scheduled(fixedRate = 5_000)
    public void tick() {
        for (long eventId : jdbc.queryForList("SELECT id FROM events", Long.class)) {
            admit(eventId);
            pushPositions(eventId);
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
            long id = Long.parseLong(userId);
            String permit = permits.issue(id, eventId, PERMIT_TTL);
            redisson.getBucket(permitKey(eventId, id), StringCodec.INSTANCE).set(permit);
            connections.send(eventId, id, "admitted", permit);
        }
    }

    // one ZRANK per connected user per tick, O(connected) per instance. Past a few thousand waiting,
    // push rank at join minus an admitted:{eventId} counter instead
    private void pushPositions(long eventId) {
        RScoredSortedSet<String> room = room(eventId);
        for (long userId : connections.users(eventId)) {
            Integer rank = room.rank(String.valueOf(userId));
            if (rank != null) connections.send(eventId, userId, "position", String.valueOf(rank + 1));
        }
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
