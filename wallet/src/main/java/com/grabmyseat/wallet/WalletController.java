package com.grabmyseat.wallet;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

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
    public ResponseEntity<WalletResult> debit(@PathVariable long userId, @Valid @RequestBody AmountRequest body) {
        WalletResult result = wallets.debit(userId, body.amountPaise());
        return ResponseEntity.status(result.status().equals("INSUFFICIENT") ? 402 : 200).body(result);
    }

    @GetMapping("/wallets/{userId}")
    public BalanceResponse balance(@PathVariable long userId) {
        return new BalanceResponse(userId, wallets.balance(userId));
    }
}
