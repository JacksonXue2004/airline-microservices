package com.yu.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.junit.jupiter.api.Assertions.*;

/** Seat holds against a real MySQL 8.4, with the same connection settings as the Compose stack. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers(disabledWithoutDocker = true)
class InventoryServiceIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withUrlParam("connectionTimeZone", "UTC").withUrlParam("forceConnectionTimeZoneToSession", "true");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
    }

    private static final AtomicLong FLIGHTS = new AtomicLong(1000);
    @Autowired InventoryService inventory;
    @Autowired JdbcTemplate db;

    private static InventoryService.Request seats(long flight, int capacity, Duration holdFor) {
        Instant until = Instant.now().plus(holdFor);
        return new InventoryService.Request(flight, capacity, until, until);
    }

    @Test
    void fiftyConcurrentHoldsForTenSeatsAcceptExactlyTen() throws Exception {
        long flight = FLIGHTS.incrementAndGet();
        var request = seats(flight, 10, Duration.ofMinutes(10));
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(50);
        var answers = new ArrayList<Future<Boolean>>();
        for (int i = 0; i < 50; i++) answers.add(pool.submit(() -> {
            start.await();
            return inventory.reserve(UUID.randomUUID(), request);
        }));
        start.countDown();
        int accepted = 0;
        for (var answer : answers) if (answer.get(60, TimeUnit.SECONDS)) accepted++;
        pool.shutdown();

        assertEquals(10, accepted);
        var snapshot = inventory.snapshot(flight, 10);
        assertEquals(10, snapshot.held());
        assertEquals(0, snapshot.available());
        assertEquals(50, db.queryForObject("SELECT COUNT(*) FROM seat_hold WHERE flight_id=?", Integer.class, flight),
                "declined requests are remembered too, so a retry gets the same answer");
    }

    @Test
    void retryingAHoldReturnsTheFirstAnswer() {
        long flight = FLIGHTS.incrementAndGet();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID();
        assertTrue(inventory.reserve(first, seats(flight, 1, Duration.ofMinutes(10))));
        assertFalse(inventory.reserve(second, seats(flight, 1, Duration.ofMinutes(10))));

        assertTrue(inventory.reserve(first, seats(flight, 1, Duration.ofMinutes(10))));
        assertFalse(inventory.settle(first, false), "cancelling releases the seat");
        assertFalse(inventory.reserve(second, seats(flight, 1, Duration.ofMinutes(10))), "a declined booking stays declined");
        assertTrue(inventory.reserve(third, seats(flight, 1, Duration.ofMinutes(10))), "the released seat goes to a new booking");
        assertEquals(3, db.queryForObject("SELECT COUNT(*) FROM seat_hold WHERE flight_id=?", Integer.class, flight));
    }

    @Test
    void anExpiredHoldFreesItsSeatAndCannotBeSoldLater() throws Exception {
        long flight = FLIGHTS.incrementAndGet();
        UUID late = UUID.randomUUID(), next = UUID.randomUUID();
        assertTrue(inventory.reserve(late, seats(flight, 1, Duration.ofSeconds(2))));
        Thread.sleep(3000);

        assertTrue(inventory.reserve(next, seats(flight, 1, Duration.ofMinutes(10))), "the expired hold no longer counts");
        assertFalse(inventory.settle(late, true), "a payment after expiry is not given the seat, so the saga refunds it");
        assertTrue(inventory.settle(next, true));
        assertTrue(inventory.settle(next, true), "settling twice is harmless");
        var snapshot = inventory.snapshot(flight, 1);
        assertEquals(1, snapshot.sold());
        assertEquals(0, snapshot.held());
        assertEquals(0, snapshot.available());
    }

    @Test
    void aSoldSeatIsNotReleasedByALateCancellation() {
        long flight = FLIGHTS.incrementAndGet();
        UUID booking = UUID.randomUUID();
        assertTrue(inventory.reserve(booking, seats(flight, 1, Duration.ofMinutes(10))));
        assertTrue(inventory.settle(booking, true));
        assertTrue(inventory.settle(booking, false), "settle reports the seat as sold instead of releasing it");
        assertFalse(inventory.reserve(UUID.randomUUID(), seats(flight, 1, Duration.ofMinutes(10))));
    }

    @Test
    void holdsAreDeclinedOnceTheQuoteOrHoldWindowHasPassed() {
        long flight = FLIGHTS.incrementAndGet();
        Instant past = Instant.now().minusSeconds(1), future = Instant.now().plusSeconds(600);
        assertFalse(inventory.reserve(UUID.randomUUID(), new InventoryService.Request(flight, 5, past, future)));
        assertFalse(inventory.reserve(UUID.randomUUID(), new InventoryService.Request(flight, 5, future, past)));
        assertThrows(ResponseStatusException.class,
                () -> inventory.reserve(UUID.randomUUID(), new InventoryService.Request(flight, -1, future, future)));
        assertEquals(5, inventory.snapshot(flight, 5).available());
    }
}
