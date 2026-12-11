package com.yu.service;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Simulated payments and the payment outbox on a real MySQL 8.4. Booking lookups go to a local stub; the
 * Kafka producer is a mock that can acknowledge or fail.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers(disabledWithoutDocker = true)
class PaymentOutboxIntegrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    static final Map<String, String> BOOKING_STATES = new ConcurrentHashMap<>();
    static final HttpServer BOOKINGS = bookingStub();

    @DynamicPropertySource
    static void wiring(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("booking.url", () -> "http://127.0.0.1:" + BOOKINGS.getAddress().getPort());
    }

    @MockitoBean KafkaTemplate<String, String> kafka;
    @Autowired PaymentService payments;
    @Autowired PaymentOutbox outbox;
    @Autowired JdbcTemplate db;
    private volatile boolean brokerDown;

    @BeforeEach
    void broker() {
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(call -> brokerDown
                ? CompletableFuture.failedFuture(new IllegalStateException("broker unavailable"))
                : CompletableFuture.completedFuture(null));
    }

    @AfterEach
    void brokerBack() {
        brokerDown = false;
    }

    @AfterAll
    static void stopBookingStub() {
        BOOKINGS.stop(0);
    }

    private static HttpServer bookingStub() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/bookings/", exchange -> {
                String id = exchange.getRequestURI().getPath().substring("/api/bookings/".length());
                String state = BOOKING_STATES.get(id);
                byte[] body = state == null ? new byte[0] : """
                        {"id":"%s","fareUsd":120.05,"state":"%s"}""".formatted(id, state).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders("DOWN".equals(state) ? 503 : state == null ? 404 : 200, body.length == 0 ? -1 : body.length);
                if (body.length > 0 && !"DOWN".equals(state)) exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID booking(String state) {
        UUID id = UUID.randomUUID();
        BOOKING_STATES.put(id.toString(), state);
        return id;
    }

    private String outcomeInOutbox(UUID booking) {
        return db.queryForObject("SELECT outcome FROM payment_outbox WHERE booking_id=?", String.class, booking.toString());
    }

    private boolean sent(UUID booking) {
        return db.queryForObject("SELECT sent FROM payment_outbox WHERE booking_id=?", Boolean.class, booking.toString());
    }

    @Test
    void aPaymentAndItsOutboxRowAreWrittenTogether() {
        UUID booking = booking("HELD");
        var receipt = payments.simulate(booking, 7, true);

        assertEquals("PAID", receipt.status());
        assertEquals(0, receipt.amount().compareTo(new java.math.BigDecimal("120.05")));
        assertEquals("PAID", db.queryForObject("SELECT status FROM payment WHERE booking_id=?", String.class, booking.toString()));
        assertEquals("PAID", outcomeInOutbox(booking));
    }

    @Test
    void aRepeatedCallbackKeepsTheFirstOutcome() {
        UUID booking = booking("HELD");
        assertEquals("FAILED", payments.simulate(booking, 7, false).status());
        assertEquals("FAILED", payments.simulate(booking, 7, true).status());
        assertEquals("FAILED", outcomeInOutbox(booking));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM payment_outbox WHERE booking_id=?", Integer.class, booking.toString()));
    }

    @Test
    void racingCallbacksAgreeOnOneOutcome() throws Exception {
        for (int round = 0; round < 10; round++) {
            UUID booking = booking("HELD");
            var start = new CountDownLatch(1);
            var pool = Executors.newFixedThreadPool(2);
            Future<String> paid = pool.submit(() -> { start.await(); return payments.simulate(booking, 7, true).status(); });
            Future<String> failed = pool.submit(() -> { start.await(); return payments.simulate(booking, 7, false).status(); });
            start.countDown();
            String first = paid.get(30, TimeUnit.SECONDS), second = failed.get(30, TimeUnit.SECONDS);
            pool.shutdown();
            assertEquals(first, second, "both callers see the outcome that was stored");
            assertEquals(first, outcomeInOutbox(booking));
        }
    }

    @Test
    void onlyAHeldBookingCanBePaid() {
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> payments.simulate(booking("CONFIRMED"), 7, true)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> payments.simulate(UUID.randomUUID(), 7, true)).getStatusCode().value());
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> payments.simulate(booking("DOWN"), 7, true)).getStatusCode().value());
    }

    @Test
    void theOutboxMarksAResultSentOnlyAfterTheBrokerAcknowledgesIt() throws Exception {
        brokerDown = true;
        UUID booking = booking("HELD");
        payments.simulate(booking, 7, true);
        assertThrows(Exception.class, outbox::publish);
        assertFalse(sent(booking), "a result the broker never acknowledged stays in the outbox");

        brokerDown = false;
        outbox.publish();
        assertTrue(sent(booking));
        verify(kafka, atLeastOnce()).send("airline.payment.result.v1", booking.toString(), "PAID");
    }

    @Test
    void aRefundMarksThePaymentRefundedAndCanBeRepeated() {
        UUID paid = booking("HELD");
        payments.simulate(paid, 7, true);
        payments.refund(paid);
        payments.refund(paid);
        assertEquals("REFUNDED", db.queryForObject("SELECT status FROM payment WHERE booking_id=?", String.class, paid.toString()));

        UUID failed = booking("HELD");
        payments.simulate(failed, 7, false);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> payments.refund(failed)).getStatusCode().value());
    }
}
