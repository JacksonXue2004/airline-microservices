package com.yu.service;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Quotes are only issued for bookable departures; flight-ops is a local stub. */
class FareServiceTest {
    private static final Map<Long, String> DEPARTURES = new ConcurrentHashMap<>();
    private static HttpServer flightOps;
    private final JdbcTemplate db = mock(JdbcTemplate.class);

    @BeforeAll
    static void startFlightOps() throws IOException {
        flightOps = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        flightOps.createContext("/api/flight-instances/", exchange -> {
            long id = Long.parseLong(exchange.getRequestURI().getPath().substring("/api/flight-instances/".length()));
            byte[] body = DEPARTURES.getOrDefault(id, "").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(body.length == 0 ? 404 : 200, body.length == 0 ? -1 : body.length);
            if (body.length > 0) exchange.getResponseBody().write(body);
            exchange.close();
        });
        flightOps.start();
    }

    @AfterAll
    static void stopFlightOps() {
        flightOps.stop(0);
    }

    private FareService fares() {
        return new FareService(db, "http://127.0.0.1:" + flightOps.getAddress().getPort());
    }

    private static void departure(long id, String status, boolean active, LocalDate day) {
        DEPARTURES.put(id, """
                {"id":%d,"flightNumber":"TS%d","status":"%s","isActive":%s,"fareUsd":199.00,
                 "availableSeats":12,"departureDateTime":"%sT08:30:00"}""".formatted(id, id, status, active, day));
    }

    @Test
    void aBookableDepartureGetsATwoMinuteQuoteThatIsStored() {
        departure(1, "SCHEDULED", true, LocalDate.now().plusDays(30));
        var quote = fares().quote(1);

        assertEquals(0, quote.fareUsd().compareTo(new java.math.BigDecimal("199.00")));
        assertEquals(12, quote.initialSeats());
        Duration validity = Duration.between(Instant.now(), quote.validUntil());
        assertTrue(validity.compareTo(Duration.ofSeconds(110)) > 0 && validity.compareTo(Duration.ofSeconds(120)) <= 0);
        verify(db).update(eq("INSERT INTO quote VALUES (?,?,?,?)"), eq(quote.id()), eq(1L), eq(quote.fareUsd()),
                any(Timestamp.class));
    }

    @Test
    void cancelledInactiveOrPastDeparturesAreNotQuoted() {
        departure(2, "CANCELLED", true, LocalDate.now().plusDays(30));
        departure(3, "SCHEDULED", false, LocalDate.now().plusDays(30));
        departure(4, "SCHEDULED", true, LocalDate.now().minusDays(1));
        for (long id : new long[]{2, 3, 4}) {
            assertEquals(409, assertThrows(ResponseStatusException.class, () -> fares().quote(id)).getStatusCode().value());
        }
        verifyNoInteractions(db);
    }

    @Test
    void aDepartureThatDoesNotExistIsNotFound() {
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> fares().quote(999)).getStatusCode().value());
        verifyNoInteractions(db);
    }
}
