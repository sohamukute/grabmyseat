package com.grabmyseat.booking.saga;

import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class WalletClient {

    record AmountBody(long amountPaise) {}
    record Reply(String status) {}
    record Balance(long balancePaise) {}

    private final RestClient rest;

    public WalletClient(RestClient.Builder builder, @Value("${grabmyseat.wallet-url}") String walletUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.rest = builder.baseUrl(walletUrl).requestFactory(factory).build();
    }

    // DEBITED or INSUFFICIENT
    public String debit(UUID sagaId, long userId, long amountPaise) {
        return post("/wallets/{userId}/debits", userId, sagaId + ":debit", amountPaise);
    }

    // REFUNDED or NOTHING_TO_REFUND
    public String refund(UUID sagaId, long userId, long amountPaise) {
        return post("/wallets/{userId}/refunds", userId, sagaId + ":refund", amountPaise);
    }

    public long balance(long userId) {
        return rest.get().uri("/wallets/{userId}", userId).retrieve().body(Balance.class).balancePaise();
    }

    private String post(String path, long userId, String key, long amountPaise) {
        Reply reply = rest.post()
                .uri(path, userId)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AmountBody(amountPaise))
                .retrieve()
                .onStatus(s -> s.value() == 402, (req, res) -> { }) // 402 is a normal answer, read its body
                .body(Reply.class);
        return reply.status();
    }
}
