package com.grabmyseat.wallet;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WalletService {

    public record WalletResult(String status, long balancePaise) {
    }

    public record LedgerRow(long id, long deltaPaise, String idempotencyKey, OffsetDateTime createdAt) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public WalletService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public WalletResult debit(long userId, long amount, String key) {
        WalletResult saved = claimKey(key);
        if (saved != null) {
            return saved;
        }

        // a refund for this saga already ran (sweeper beat a slow debit): never take the money now
        lockWallet(userId);
        String refundKey = key.substring(0, key.lastIndexOf(':')) + ":refund";
        Integer refunded = jdbc.queryForObject(
                "SELECT count(*) FROM processed_requests WHERE idempotency_key = :key",
                Map.of("key", refundKey), Integer.class);
        if (refunded > 0) {
            WalletResult result = new WalletResult("CANCELLED", balanceOrZero(userId));
            saveResponse(key, result);
            return result;
        }

        List<Long> updated = jdbc.queryForList("""
                UPDATE wallets SET balance_paise = balance_paise - :amount
                WHERE user_id = :user AND balance_paise >= :amount
                RETURNING balance_paise
                """, Map.of("amount", amount, "user", userId), Long.class);

        WalletResult result;
        if (updated.isEmpty()) {
            result = new WalletResult("INSUFFICIENT", balanceOrZero(userId));
        } else {
            addLedgerRow(userId, -amount, key);
            result = new WalletResult("DEBITED", updated.get(0));
        }
        saveResponse(key, result);
        return result;
    }

    @Transactional
    public WalletResult refund(long userId, String key) {
        if (!key.endsWith(":refund")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "refund key must end with :refund");
        }
        WalletResult saved = claimKey(key);
        if (saved != null) {
            return saved;
        }
        lockWallet(userId);

        // credit back what was really debited, not what the caller says
        String debitKey = key.substring(0, key.length() - ":refund".length()) + ":debit";
        List<Long> debits = jdbc.queryForList("""
                SELECT delta_paise FROM wallet_ledger
                WHERE idempotency_key = :key AND user_id = :user
                """, Map.of("key", debitKey, "user", userId), Long.class);

        WalletResult result;
        if (debits.isEmpty()) {
            result = new WalletResult("NOTHING_TO_REFUND", balanceOrZero(userId));
        } else {
            long amount = Math.abs(debits.get(0));
            long balance = jdbc.queryForObject("""
                    UPDATE wallets SET balance_paise = balance_paise + :amount
                    WHERE user_id = :user
                    RETURNING balance_paise
                    """, Map.of("amount", amount, "user", userId), Long.class);
            addLedgerRow(userId, amount, key);
            result = new WalletResult("REFUNDED", balance);
        }
        saveResponse(key, result);
        return result;
    }

    public long balance(long userId) {
        List<Long> rows = jdbc.queryForList("SELECT balance_paise FROM wallets WHERE user_id = :user",
                Map.of("user", userId), Long.class);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no wallet for user " + userId);
        }
        return rows.get(0);
    }

    public List<LedgerRow> ledger(long userId) {
        return jdbc.query("""
                SELECT id, delta_paise, idempotency_key, created_at FROM wallet_ledger
                WHERE user_id = :user ORDER BY id
                """, Map.of("user", userId), new DataClassRowMapper<>(LedgerRow.class));
    }

    // returns null if the key is new, otherwise the response saved the first time.
    // a parallel request with the same key blocks on the unique index until the first one commits.
    private WalletResult claimKey(String key) {
        int inserted = jdbc.update("""
                INSERT INTO processed_requests (idempotency_key) VALUES (:key)
                ON CONFLICT (idempotency_key) DO NOTHING
                """, Map.of("key", key));
        if (inserted == 1) {
            return null;
        }
        String response = jdbc.queryForObject(
                "SELECT response FROM processed_requests WHERE idempotency_key = :key",
                Map.of("key", key), String.class);
        String[] parts = response.split(":");
        return new WalletResult(parts[0], Long.parseLong(parts[1]));
    }

    private void saveResponse(String key, WalletResult result) {
        jdbc.update("UPDATE processed_requests SET response = :response WHERE idempotency_key = :key",
                Map.of("response", result.status() + ":" + result.balancePaise(), "key", key));
    }

    private void addLedgerRow(long userId, long delta, String key) {
        jdbc.update("""
                INSERT INTO wallet_ledger (user_id, delta_paise, idempotency_key)
                VALUES (:user, :delta, :key)
                """, Map.of("user", userId, "delta", delta, "key", key));
    }

    // debit and refund of one user take turns, so each sees the other's committed rows
    private void lockWallet(long userId) {
        jdbc.queryForList("SELECT user_id FROM wallets WHERE user_id = :user FOR UPDATE",
                Map.of("user", userId), Long.class);
    }

    private long balanceOrZero(long userId) {
        List<Long> rows = jdbc.queryForList("SELECT balance_paise FROM wallets WHERE user_id = :user",
                Map.of("user", userId), Long.class);
        return rows.isEmpty() ? 0 : rows.get(0);
    }
}
