package com.grabmyseat.booking.user;

import com.grabmyseat.booking.saga.WalletClient;
import java.security.Principal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

@RestController
public class MeController {

    // balance is null when the wallet is down, the page still works without it
    public record Me(String username, Long balancePaise) {}

    private final UserService users;
    private final WalletClient wallet;

    public MeController(UserService users, WalletClient wallet) {
        this.users = users;
        this.wallet = wallet;
    }

    // the frontend calls this on sign in, so a wrong password shows up right away
    @GetMapping("/api/me")
    public Me me(Principal principal) {
        Long balance;
        try {
            balance = wallet.balance(users.idOf(principal));
        } catch (RestClientException e) {
            balance = null;
        }
        return new Me(principal.getName(), balance);
    }
}
