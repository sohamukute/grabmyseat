package com.grabmyseat.booking.saga;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

@Component
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    record Row(long id, UUID sagaId, String eventType) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final RedissonClient redisson;
    private final SagaService saga;
    private final WalletClient wallet;
    private final Compensator compensator;

    public OutboxDispatcher(JdbcTemplate jdbc, TransactionTemplate tx, RedissonClient redisson,
                            SagaService saga, WalletClient wallet, Compensator compensator) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.redisson = redisson;
        this.saga = saga;
        this.wallet = wallet;
        this.compensator = compensator;
    }

    @Scheduled(fixedDelay = 500)
    public void tick() {
        // one active dispatcher across instances keeps the outbox in order
        RLock lock = redisson.getLock("saga:dispatcher");
        try {
            if (!lock.tryLock(0, 30, TimeUnit.SECONDS)) return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        try {
            runBatch();
        } finally {
            if (lock.isHeldByCurrentThread()) lock.unlock();
        }
    }

    private void runBatch() {
        // bigserial ids can commit out of order, a slow transaction can commit id 10 after
        // we already moved the cursor past 11. Waiting 2 seconds covers short transactions; any row
        // still skipped belongs to a saga that will pass its deadline, and the sweeper compensates it.
        List<Row> rows = jdbc.query("""
                SELECT id, saga_id, event_type FROM saga_outbox
                WHERE id > (SELECT last_id FROM outbox_cursor WHERE name = 'dispatcher')
                  AND created_at < now() - interval '2 seconds'
                ORDER BY id
                LIMIT 100
                """, (rs, i) -> new Row(rs.getLong("id"), rs.getObject("saga_id", UUID.class),
                        rs.getString("event_type")));
        for (Row row : rows) {
            try {
                if (!handle(row)) return;
            } catch (SagaMovedOnException e) {
                advance(row.id());
            }
        }
    }

    // false means stop this batch and retry the same row next tick
    private boolean handle(Row row) {
        UUID id = row.sagaId();
        switch (row.eventType()) {
            case "SAGA_STARTED" -> inTx(row, () -> {
                SagaService.Saga s = saga.find(id);
                saga.transition(id, SagaState.STARTED, SagaState.DEBIT_PENDING, s.version(), "DEBIT_REQUESTED",
                        "{\"amountPaise\":" + s.amountPaise() + ",\"key\":\"" + id + ":debit\"}");
            });
            case "DEBIT_REQUESTED" -> {
                SagaService.Saga s = saga.find(id);
                // past the deadline the sweeper undoes it, never move forward (D36)
                if (s.state() != SagaState.DEBIT_PENDING || s.overdue()) {
                    advance(row.id());
                    return true;
                }
                String result;
                try {
                    result = wallet.debit(id, s.userId(), s.amountPaise());
                } catch (RestClientException e) {
                    log.warn("debit for saga {} failed, retry next tick: {}", id, e.getMessage());
                    return false;
                }
                if ("DEBITED".equals(result)) {
                    inTx(row, () -> saga.transition(id, SagaState.DEBIT_PENDING, SagaState.DEBITED, s.version(),
                            "WALLET_DEBITED", "{\"key\":\"" + id + ":debit\"}"));
                } else if ("INSUFFICIENT".equals(result)) {
                    inTx(row, () -> saga.transition(id, SagaState.DEBIT_PENDING, SagaState.COMPENSATING, s.version(),
                            "COMPENSATION_STARTED", "{\"reason\":\"insufficient\"}"));
                } else {
                    log.warn("unexpected wallet status {} for saga {}", result, id);
                    return false;
                }
            }
            case "WALLET_DEBITED" -> inTx(row, () -> {
                SagaService.Saga s = saga.find(id);
                jdbc.update("UPDATE seats SET status = 'SOLD', held_until = NULL WHERE booking_id = ? AND status = 'HELD'",
                        s.bookingId());
                jdbc.update("UPDATE bookings SET status = 'CONFIRMED' WHERE id = ?", s.bookingId());
                saga.transition(id, SagaState.DEBITED, SagaState.CONFIRMED, s.version(), "SAGA_CONFIRMED",
                        "{\"bookingId\":\"" + s.bookingId() + "\"}");
            });
            case "COMPENSATION_STARTED" -> {
                try {
                    compensator.compensate(id);
                } catch (SagaMovedOnException e) {
                    // someone else compensated it
                } catch (RuntimeException e) {
                    // saga stays COMPENSATING with a deadline, the sweeper retries it
                    log.warn("compensation of saga {} failed, leaving it to the sweeper: {}", id, e.getMessage());
                }
                advance(row.id());
            }
            default -> advance(row.id());
        }
        return true;
    }

    // the next step's state change and the cursor move commit together
    private void inTx(Row row, Runnable work) {
        tx.executeWithoutResult(status -> {
            work.run();
            advance(row.id());
        });
    }

    private void advance(long rowId) {
        jdbc.update("UPDATE outbox_cursor SET last_id = ? WHERE name = 'dispatcher'", rowId);
    }
}
