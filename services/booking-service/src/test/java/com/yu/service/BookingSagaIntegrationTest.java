package com.yu.service;

import com.yu.repository.BookingRepository.Booking;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bookings and the payment saga on real MySQL and Kafka. Fare, inventory and payment are stubbed over HTTP
 * ({@link Downstream}); payment results are produced to Kafka as payment-service's outbox would.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Testcontainers(disabledWithoutDocker = true)
class BookingSagaIntegrationTest {
    private static final String RESULTS = "airline.payment.result.v1";
    private static final String TICKETS = "airline.ticket.issued.v1";
    private static final String EMAIL = "pat@example.test";

    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withUrlParam("connectionTimeZone", "UTC").withUrlParam("forceConnectionTimeZoneToSession", "true");
    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.0.0");
    static final Downstream DOWNSTREAM = new Downstream();
    private static final AtomicLong FLIGHTS = new AtomicLong(500);

    @DynamicPropertySource
    static void wiring(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("fare.url", DOWNSTREAM::url);
        registry.add("inventory.url", DOWNSTREAM::url);
        registry.add("payment.url", DOWNSTREAM::url);
    }

    @Autowired BookingService bookings;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate db;

    @AfterEach
    void healDownstream() {
        DOWNSTREAM.reset();
    }

    @AfterAll
    static void stopDownstream() {
        DOWNSTREAM.stop();
    }

    private Booking held() {
        return bookings.reserve(7, UUID.randomUUID(), FLIGHTS.incrementAndGet(), EMAIL);
    }

    private String stateOf(String booking) {
        return db.queryForObject("SELECT state FROM booking WHERE id=?", String.class, booking);
    }

    private void publish(String key, String outcome) throws Exception {
        kafka.send(RESULTS, key, outcome).get(10, TimeUnit.SECONDS);
    }

    private static void await(String what, BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) fail("timed out waiting until " + what);
            Thread.sleep(200);
        }
    }

    private void awaitState(String booking, String state) throws InterruptedException {
        await(booking + " is " + state, () -> state.equals(stateOf(booking)));
    }

    @Test
    void theSameKeyReturnsTheSameBookingAndAsksForOneQuote() {
        long flight = FLIGHTS.incrementAndGet();
        UUID key = UUID.randomUUID();
        Booking first = bookings.reserve(7, key, flight, EMAIL);
        Booking again = bookings.reserve(7, key, flight, EMAIL);

        assertEquals(first.id(), again.id());
        assertEquals("HELD", again.state());
        assertEquals(1, DOWNSTREAM.quotes.get(flight));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM booking WHERE user_id=7 AND request_key=?",
                Integer.class, key.toString()));
        assertEquals(EMAIL, db.queryForObject("SELECT recipient FROM ticket_delivery WHERE booking_id=?",
                String.class, first.id()));
    }

    @Test
    void aKeyBelongsToOnePassengerAndOneFlight() {
        long flight = FLIGHTS.incrementAndGet();
        UUID key = UUID.randomUUID();
        Booking mine = bookings.reserve(7, key, flight, EMAIL);
        Booking theirs = bookings.reserve(8, key, flight, "sam@example.test");
        assertNotEquals(mine.id(), theirs.id());

        var reused = assertThrows(ResponseStatusException.class, () -> bookings.reserve(7, key, flight + 1000, EMAIL));
        assertEquals(409, reused.getStatusCode().value());
    }

    @Test
    void aDeclinedHoldStaysDeclinedOnRetry() {
        long flight = FLIGHTS.incrementAndGet();
        UUID key = UUID.randomUUID();
        DOWNSTREAM.holdAccepted = false;
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> bookings.reserve(7, key, flight, EMAIL)).getStatusCode().value());

        DOWNSTREAM.holdAccepted = true;
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> bookings.reserve(7, key, flight, EMAIL)).getStatusCode().value());
        assertEquals("DECLINED", db.queryForObject("SELECT state FROM booking WHERE user_id=7 AND request_key=?",
                String.class, key.toString()));
    }

    @Test
    void anInventoryOutageAsksTheClientToRetryWithTheSameKey() {
        long flight = FLIGHTS.incrementAndGet();
        UUID key = UUID.randomUUID();
        DOWNSTREAM.holdStatus = 503;
        assertEquals(503, assertThrows(ResponseStatusException.class,
                () -> bookings.reserve(7, key, flight, EMAIL)).getStatusCode().value());

        DOWNSTREAM.holdStatus = 200;
        assertEquals("HELD", bookings.reserve(7, key, flight, EMAIL).state());
        assertEquals(1, DOWNSTREAM.quotes.get(flight), "the retry reuses the stored quote");
    }

    @Test
    void passengersCannotReadOrCancelEachOthersBookings() {
        Booking booking = held();
        UUID id = UUID.fromString(booking.id());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> bookings.get(8, id)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> bookings.cancel(8, id)).getStatusCode().value());
        assertEquals("HELD", stateOf(booking.id()));
    }

    @Test
    void aCancellationWaitsForInventoryAndThenCompletes() {
        Booking booking = held();
        DOWNSTREAM.settleStatus = 503;
        assertEquals("CANCEL_PENDING", bookings.cancel(7, UUID.fromString(booking.id())).state());

        DOWNSTREAM.settleStatus = 200;
        bookings.retryCancellations();
        assertEquals("CANCELLED", stateOf(booking.id()));
        assertTrue(DOWNSTREAM.settlesFor(booking.id()).stream().allMatch(s -> s.endsWith("paid=false")));
    }

    @Test
    void aPaymentWithinTheHoldConfirmsTheBookingAndIssuesTheTicket() throws Exception {
        Booking booking = held();
        try (var tickets = ticketConsumer()) {
            publish(booking.id(), "PAID");
            awaitState(booking.id(), "CONFIRMED");

            ConsumerRecord<String, String> ticket = nextTicketFor(tickets, booking.id());
            assertTrue(ticket.value().contains(EMAIL));
            assertTrue(ticket.value().contains("Ticket number: ET-" + booking.id()));
        }
        assertEquals(List.of(booking.id() + " paid=true"), DOWNSTREAM.settlesFor(booking.id()));
        assertEquals(0, DOWNSTREAM.refundsFor(booking.id()));
        await("the ticket is marked published", () -> Boolean.TRUE.equals(db.queryForObject(
                "SELECT published FROM ticket_delivery WHERE booking_id=?", Boolean.class, booking.id())));
    }

    @Test
    void aPaymentAfterTheHoldExpiredIsRefunded() throws Exception {
        Booking booking = held();
        DOWNSTREAM.expiredHolds.add(booking.id());
        publish(booking.id(), "PAID");

        awaitState(booking.id(), "REFUNDED");
        assertEquals(1, DOWNSTREAM.refundsFor(booking.id()));
    }

    @Test
    void aPaymentForACancelledHoldIsRefunded() throws Exception {
        Booking booking = held();
        bookings.cancel(7, UUID.fromString(booking.id()));
        assertEquals("CANCELLED", stateOf(booking.id()));

        publish(booking.id(), "PAID");
        awaitState(booking.id(), "REFUNDED");
        assertTrue(DOWNSTREAM.settlesFor(booking.id()).stream().allMatch(s -> s.endsWith("paid=false")),
                "the seat of a cancelled booking is never sold");
    }

    @Test
    void aFailedPaymentReleasesTheSeat() throws Exception {
        Booking booking = held();
        publish(booking.id(), "FAILED");

        awaitState(booking.id(), "PAYMENT_FAILED");
        assertEquals(List.of(booking.id() + " paid=false"), DOWNSTREAM.settlesFor(booking.id()));
    }

    @Test
    void aRepeatedResultChangesNothing() throws Exception {
        Booking booking = held();
        publish(booking.id(), "PAID");
        awaitState(booking.id(), "CONFIRMED");
        publish(booking.id(), "PAID");
        publish(booking.id(), "FAILED");

        Booking marker = held();
        publish(marker.id(), "PAID");
        awaitState(marker.id(), "CONFIRMED");
        assertEquals("CONFIRMED", stateOf(booking.id()));
        assertEquals(1, DOWNSTREAM.settlesFor(booking.id()).size());
    }

    @Test
    void aRefundThatFailsIsRetriedUntilItGoesThrough() throws Exception {
        Booking booking = held();
        DOWNSTREAM.expiredHolds.add(booking.id());
        DOWNSTREAM.refundStatus = 503;
        publish(booking.id(), "PAID");

        await("two refund attempts", () -> DOWNSTREAM.refundsFor(booking.id()) >= 2);
        assertEquals("REFUND_PENDING", stateOf(booking.id()));
        DOWNSTREAM.refundStatus = 200;
        awaitState(booking.id(), "REFUNDED");
    }

    @Test
    void replayingTheRequestOfAConfirmedBookingReturnsIt() throws Exception {
        long flight = FLIGHTS.incrementAndGet();
        UUID key = UUID.randomUUID();
        Booking booking = bookings.reserve(7, key, flight, EMAIL);
        publish(booking.id(), "PAID");
        awaitState(booking.id(), "CONFIRMED");

        Booking replay = bookings.reserve(7, key, flight, EMAIL);
        assertEquals(booking.id(), replay.id());
        assertEquals("CONFIRMED", replay.state());
    }

    @Test
    void bookingADepartureThatDoesNotExistIsNotFound() {
        long flight = FLIGHTS.incrementAndGet();
        DOWNSTREAM.missingFlights.add(flight);
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> bookings.reserve(7, UUID.randomUUID(), flight, EMAIL)).getStatusCode().value());
    }

    @Test
    void aStuckRefundDoesNotHoldUpOtherPayments() throws Exception {
        Booking late = held();
        DOWNSTREAM.expiredHolds.add(late.id());
        DOWNSTREAM.refundStatus = 503;
        publish(late.id(), "PAID");
        awaitState(late.id(), "REFUND_PENDING");

        Booking onTime = held();
        publish(onTime.id(), "PAID");
        awaitState(onTime.id(), "CONFIRMED");
        assertEquals("REFUND_PENDING", stateOf(late.id()));

        DOWNSTREAM.refundStatus = 200;
        awaitState(late.id(), "REFUNDED");
    }

    @Test
    void malformedResultsDoNotHoldUpTheResultsAfterThem() throws Exception {
        publish("not-a-booking-id", "PAID");
        publish(UUID.randomUUID().toString(), "PAID");
        Booking booking = held();
        publish(booking.id(), "CHARGEBACK");
        publish(booking.id(), "PAID");

        awaitState(booking.id(), "CONFIRMED");
    }

    private static KafkaConsumer<String, String> ticketConsumer() {
        var consumer = new KafkaConsumer<String, String>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "ticket-check-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(TICKETS));
        return consumer;
    }

    private static ConsumerRecord<String, String> nextTicketFor(KafkaConsumer<String, String> consumer, String booking) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (System.nanoTime() < deadline) {
            for (var record : consumer.poll(Duration.ofMillis(500))) {
                if (booking.equals(record.key())) return record;
            }
        }
        return fail("no ticket was published for " + booking);
    }
}
