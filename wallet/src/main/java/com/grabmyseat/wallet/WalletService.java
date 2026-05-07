package com.grabmyseat.wallet;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WalletService {

    public record WalletResult(String status, long balancePaise) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public WalletService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public WalletResult debit(long userId, long amount) {
        long balance = balance(userId);
        if (balance < amount) {
            return new WalletResult("INSUFFICIENT", balance);
        }
        jdbc.update("UPDATE wallets SET balance_paise = :balance WHERE user_id = :user",
                Map.of("balance", balance - amount, "user", userId));
        return new WalletResult("DEBITED", balance - amount);
    }

    public long balance(long userId) {
        List<Long> rows = jdbc.queryForList("SELECT balance_paise FROM wallets WHERE user_id = :user",
                Map.of("user", userId), Long.class);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no wallet for user " + userId);
        }
        return rows.get(0);
    }
}
