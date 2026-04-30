package grabmyseat;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.*;
import io.gatling.javaapi.http.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.*;

// run against a server started with PERMIT_REQUIRED=false
public class FlashSaleSimulation extends Simulation {

    String baseUrl = System.getProperty("baseUrl", "http://localhost:8080");
    String password = System.getProperty("password", "pass");

    HttpProtocolBuilder httpProtocol = http
            .baseUrl(baseUrl)
            .contentTypeHeader("application/json");

    // user1 to user200, all with the same password
    List<Map<String, Object>> users = IntStream.rangeClosed(1, 200)
            .mapToObj(i -> Map.<String, Object>of("user", "user" + i, "password", password))
            .toList();

    // each virtual user wants 1 to 4 adjacent seats among seats 1-59, so they collide constantly
    Iterator<Map<String, Object>> picks = Stream.generate(() -> {
        int start = ThreadLocalRandom.current().nextInt(1, 57);
        int qty = ThreadLocalRandom.current().nextInt(1, 5);
        String seats = IntStream.range(start, start + qty)
                .mapToObj(String::valueOf).collect(Collectors.joining(","));
        return Map.<String, Object>of("seats", seats, "requestId", UUID.randomUUID().toString());
    }).iterator();

    ScenarioBuilder buyers = scenario("flash sale")
            .feed(listFeeder(users).circular())
            .feed(picks)
            .exec(http("book")
                    .post("/api/bookings")
                    .basicAuth("#{user}", "#{password}")
                    .body(StringBody("{\"eventId\":1,\"seatIds\":[#{seats}],\"requestId\":\"#{requestId}\"}"))
                    .check(status().in(202, 409)));

    {
        setUp(buyers.injectOpen(atOnceUsers(200)))
                .protocols(httpProtocol)
                .assertions(global().failedRequests().count().is(0L));
    }
}
