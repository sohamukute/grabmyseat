package com.grabmyseat.booking.user;

import com.grabmyseat.booking.capacity.CapacityGate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Seeder implements CommandLineRunner {

    private final JdbcTemplate jdbc;
    private final CapacityGate capacity;
    private final String seedPassword;

    public Seeder(JdbcTemplate jdbc, CapacityGate capacity, @Value("${grabmyseat.seed-password}") String seedPassword) {
        this.jdbc = jdbc;
        this.capacity = capacity;
        this.seedPassword = seedPassword;
    }

    @Override
    public void run(String... args) {
        Long users = jdbc.queryForObject("SELECT count(*) FROM users", Long.class);
        if (users == 0) {
            // cost 4 keeps HTTP Basic cheap when 200 load test users log in on every request
            BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
            List<Object[]> rows = new ArrayList<>();
            for (int i = 1; i <= 200; i++) {
                rows.add(new Object[] {"user" + i, encoder.encode(seedPassword)});
            }
            jdbc.batchUpdate("INSERT INTO users (username, password_hash) VALUES (?, ?) ON CONFLICT DO NOTHING", rows);
        }

        jdbc.query("""
                SELECT e.id, count(s.id) FILTER (WHERE s.status = 'AVAILABLE')
                FROM events e LEFT JOIN seats s ON s.event_id = e.id
                GROUP BY e.id
                """, rs -> {
            capacity.init(rs.getLong(1), rs.getLong(2));
        });
    }
}
