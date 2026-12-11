package com.yu.service;

import com.yu.payload.response.FlightInstanceResponse;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.*;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

/** The flight-search cache against a real Redis, and its fallback when Redis is unreachable. */
@Testcontainers(disabledWithoutDocker = true)
class FlightSearchCacheTest {
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
    private static LettuceConnectionFactory live;
    private static LettuceConnectionFactory dead;
    private static final LocalDate DAY = LocalDate.of(2027, 5, 15);

    private static LettuceConnectionFactory connect(String host, int port) {
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port),
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofMillis(500)).build());
        factory.afterPropertiesSet();
        factory.start();
        return factory;
    }

    private static FlightSearchCache cache(boolean enabled, boolean redisUp) {
        if (redisUp && live == null) live = connect(REDIS.getHost(), REDIS.getMappedPort(6379));
        if (!redisUp && dead == null) dead = connect("127.0.0.1", 1);
        return new FlightSearchCache(new StringRedisTemplate(redisUp ? live : dead), JsonMapper.builder().build(), enabled);
    }

    @AfterAll
    static void disconnect() {
        if (live != null) live.destroy();
        if (dead != null) dead.destroy();
    }

    /** A database stand-in that counts how often the search really runs. */
    private static final class Database implements Supplier<Page<FlightInstanceResponse>> {
        final AtomicInteger queries = new AtomicInteger();
        private final Pageable page;
        Database(Pageable page) { this.page = page; }
        public Page<FlightInstanceResponse> get() {
            queries.incrementAndGet();
            var flight = FlightInstanceResponse.builder().id(42L).flightNumber("TS42").fareUsd(new BigDecimal("199.00"))
                    .departureDateTime(LocalDateTime.of(2027, 5, 15, 8, 30)).availableSeats(12).build();
            return new PageImpl<>(List.of(flight), page, 31);
        }
    }

    @Test
    void aRepeatedSearchIsServedFromRedis() {
        var cache = cache(true, true);
        var page = PageRequest.of(0, 10, Sort.by("departureDateTime"));
        var database = new Database(page);

        var first = cache.find("SFO", "JFK", DAY, page, database);
        var second = cache.find("SFO", "JFK", DAY, page, database);

        assertEquals(1, database.queries.get());
        assertEquals(first.getContent(), second.getContent());
        assertEquals(31, second.getTotalElements());
        assertEquals(page, second.getPageable());
    }

    @Test
    void aFlightChangeInvalidatesEveryCachedPage() {
        var cache = cache(true, true);
        var page = PageRequest.of(0, 10);
        var database = new Database(page);
        cache.find("SEA", "LAX", DAY, page, database);
        cache.find("SEA", "LAX", DAY, page, database);

        cache.invalidate();
        cache.find("SEA", "LAX", DAY, page, database);
        assertEquals(2, database.queries.get());
    }

    @Test
    void eachPageAndSortHasItsOwnEntry() {
        var cache = cache(true, true);
        var byTime = PageRequest.of(0, 10, Sort.by("departureDateTime"));
        var byFare = PageRequest.of(0, 10, Sort.by("fareUsd"));
        var nextPage = PageRequest.of(1, 10, Sort.by("departureDateTime"));
        var database = new Database(byTime);
        for (var page : List.of(byTime, byFare, nextPage, byTime, byFare, nextPage)) cache.find("BOS", "ORD", DAY, page, database);
        assertEquals(3, database.queries.get());
    }

    @Test
    void searchStillAnswersFromTheDatabaseWhenRedisIsDown() {
        var cache = cache(true, false);
        var page = PageRequest.of(0, 10);
        var database = new Database(page);
        assertEquals(1, cache.find("SFO", "JFK", DAY, page, database).getContent().size());
        assertDoesNotThrow(cache::invalidate);
        assertEquals(1, database.queries.get());
    }

    @Test
    void aDisabledCacheAlwaysAsksTheDatabase() {
        var cache = cache(false, true);
        var page = PageRequest.of(0, 10);
        var database = new Database(page);
        cache.find("SFO", "JFK", DAY, page, database);
        cache.find("SFO", "JFK", DAY, page, database);
        assertEquals(2, database.queries.get());
    }
}
