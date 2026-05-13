package com.grabmyseat.wallet;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.grabmyseat.wallet.WalletService.LedgerRow;
import com.grabmyseat.wallet.WalletService.WalletResult;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

// internal service, only booking calls it, so there is no auth here
@RestController
public class WalletController {

    public record AmountRequest(@NotNull @Positive Long amountPaise) {
    }

    public record BalanceResponse(long userId, long balancePaise) {
    }

    private final WalletService wallets;

    public WalletController(WalletService wallets) {
        this.wallets = wallets;
    }

    @PostMapping("/wallets/{userId}/debits")
    public ResponseEntity<WalletResult> debit(@PathVariable long userId,
                                              @RequestHeader("Idempotency-Key") String key,
                                              @Valid @RequestBody AmountRequest body) {
        WalletResult result = wallets.debit(userId, body.amountPaise(), key);
        int code = switch (result.status()) {
            case "INSUFFICIENT" -> 402;
            case "CANCELLED" -> 409;
            default -> 200;
        };
        return ResponseEntity.status(code).body(result);
    }

    @PostMapping("/wallets/{userId}/refunds")
    public WalletResult refund(@PathVariable long userId,
                               @RequestHeader("Idempotency-Key") String key,
                               @Valid @RequestBody AmountRequest body) {
        return wallets.refund(userId, key);
    }

    @GetMapping("/wallets/{userId}")
    public BalanceResponse balance(@PathVariable long userId) {
        return new BalanceResponse(userId, wallets.balance(userId));
    }

    @GetMapping("/wallets/{userId}/ledger")
    public List<LedgerRow> ledger(@PathVariable long userId) {
        return wallets.ledger(userId);
    }
}
