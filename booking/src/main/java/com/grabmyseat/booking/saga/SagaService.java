package com.grabmyseat.booking.saga;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SagaService {

    record Saga(UUID id, UUID bookingId, long userId, long amountPaise, SagaState state, int version, boolean overdue) {}

    private final JdbcTemplate jdbc;
    private final long deadlineSeconds;

    public SagaService(JdbcTemplate jdbc, @Value("${grabmyseat.saga-deadline-seconds}") long deadlineSeconds) {
        this.jdbc = jdbc;
        this.deadlineSeconds = deadlineSeconds;
    }

    // joins the caller's transaction, so the hold, the saga and the outbox row commit together
    @Transactional
    public void start(UUID bookingId, long userId, long amountPaise) {
        UUID sagaId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO saga_instance (id, booking_id, user_id, amount_paise, state, deadline_at)
                VALUES (?, ?, ?, ?, 'STARTED', now() + ? * interval '1 second')
                """, sagaId, bookingId, userId, amountPaise, deadlineSeconds);
        insertOutbox(sagaId, "SAGA_STARTED",
                "{\"bookingId\":\"" + bookingId + "\",\"userId\":" + userId + ",\"amountPaise\":" + amountPaise + "}");
    }

    @Transactional
    public void transition(UUID sagaId, SagaState from, SagaState to, int expectedVersion,
                           String eventType, String payloadJson) {
        if (!from.canMoveTo(to)) throw new IllegalStateException(from + " cannot move to " + to);
        int moved = jdbc.update("""
                UPDATE saga_instance
                SET state = ?, version = version + 1, updated_at = now()
                WHERE id = ? AND state = ? AND version = ?
                """, to.name(), sagaId, from.name(), expectedVersion);
        if (moved == 0) throw new SagaMovedOnException(sagaId);
        insertOutbox(sagaId, eventType, payloadJson);
    }

    void insertOutbox(UUID sagaId, String eventType, String payloadJson) {
        jdbc.update("INSERT INTO saga_outbox (saga_id, event_type, payload) VALUES (?, ?, CAST(? AS jsonb))",
                sagaId, eventType, payloadJson);
    }

    Saga find(UUID sagaId) {
        return jdbc.queryForObject("""
                SELECT id, booking_id, user_id, amount_paise, state, version, deadline_at < now() AS overdue
                FROM saga_instance WHERE id = ?
                """, (rs, i) -> new Saga(
                        rs.getObject("id", UUID.class),
                        rs.getObject("booking_id", UUID.class),
                        rs.getLong("user_id"),
                        rs.getLong("amount_paise"),
                        SagaState.valueOf(rs.getString("state")),
                        rs.getInt("version"),
                        rs.getBoolean("overdue")), sagaId);
    }
}
