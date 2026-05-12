package com.grabmyseat.booking.saga;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class TimeoutSweeper {

    private static final Logger log = LoggerFactory.getLogger(TimeoutSweeper.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SagaService saga;
    private final Compensator compensator;

    public TimeoutSweeper(JdbcTemplate jdbc, TransactionTemplate tx, SagaService saga, Compensator compensator) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.saga = saga;
        this.compensator = compensator;
    }

    @Scheduled(fixedDelay = 10_000)
    public void sweep() {
        // step 1: claim in one short transaction, no network call while rows are locked
        List<UUID> claimed = tx.execute(status -> {
            List<UUID> ids = jdbc.query("""
                    UPDATE saga_instance s
                    SET state = 'COMPENSATING', version = s.version + 1,
                        deadline_at = now() + interval '30 seconds', updated_at = now()
                    WHERE s.id IN (
                        SELECT id FROM saga_instance
                        WHERE state IN ('STARTED', 'DEBIT_PENDING', 'DEBITED', 'COMPENSATING')
                          AND deadline_at < now()
                        ORDER BY deadline_at
                        LIMIT 50
                        FOR UPDATE SKIP LOCKED
                    )
                    RETURNING s.id
                    """, (rs, i) -> rs.getObject("id", UUID.class));
            for (UUID id : ids) {
                saga.insertOutbox(id, "COMPENSATION_STARTED", "{\"reason\":\"timeout\"}");
            }
            return ids;
        });

        // step 2: compensate outside the transaction
        for (UUID id : claimed) {
            Integer attempts = jdbc.queryForObject(
                    "SELECT count(*) FROM saga_outbox WHERE saga_id = ? AND event_type = 'COMPENSATION_STARTED'",
                    Integer.class, id);
            if (attempts >= 5) {
                log.warn("saga {} claimed {} times and still not compensated, needs a human", id, attempts);
            }
            try {
                compensator.compensate(id);
            } catch (SagaMovedOnException e) {
                // the dispatcher finished it first, fine
            } catch (RuntimeException e) {
                log.warn("compensation of saga {} failed, retry after the new deadline: {}", id, e.getMessage());
            }
        }
    }
}
