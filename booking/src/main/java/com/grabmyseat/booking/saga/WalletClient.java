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

    private final RestClient rest;

    public WalletClient(RestClient.Builder builder, @Value("${grabmyseat.wallet-url}") String walletUrl) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.rest = builder.baseUrl(walletUrl).requestFactory(factory).build();
    }

    // DEBITED or INSUFFICIENT
    public String debit(UUID sagaId, long userId, long amountPaise) {
        Reply reply = rest.post()
                .uri("/wallets/{userId}/debits", userId)
                .header("Idempotency-Key", sagaId + ":debit")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AmountBody(amountPaise))
                .retrieve()
                .onStatus(s -> s.value() == 402, (req, res) -> { }) // 402 is a normal answer, read its body
                .body(Reply.class);
        return reply.status();
    }
}
