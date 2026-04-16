package com.grabmyseat.booking.user;

import java.security.Principal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class UserService {

    private final JdbcTemplate jdbc;

    public UserService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long idOf(Principal principal) {
        return jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, principal.getName());
    }
}
