package com.yu.service;

import com.yu.payload.response.FlightInstanceResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.JacksonException;

@Component
public class FlightSearchCache {
    private static final String GENERATION = "search:v1:generation";
    private static final Duration TTL = Duration.ofSeconds(30);
    private record Result(List<FlightInstanceResponse> content, long total) {}
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean enabled;

    public FlightSearchCache(StringRedisTemplate redis, ObjectMapper json,
                             @Value("${flight.search-cache.enabled:false}") boolean enabled) {
        this.redis = redis;
        this.json = json;
        this.enabled = enabled;
    }

    public Page<FlightInstanceResponse> find(String origin, String destination, LocalDate date, Pageable page,
                                              Supplier<Page<FlightInstanceResponse>> database) {
        if (!enabled || page.isUnpaged()) return database.get();
        String key;
        try {
            String generation = redis.opsForValue().get(GENERATION);
            if (generation == null) {
                redis.opsForValue().setIfAbsent(GENERATION, UUID.randomUUID().toString());
                generation = redis.opsForValue().get(GENERATION);
            }
            if (generation == null) return database.get();
            var sorts = page.getSort().stream().map(order -> List.of(order.getProperty(), order.getDirection().name(),
                    order.getNullHandling().name(), String.valueOf(order.isIgnoreCase()))).toList();
            key = "search:v1:page:" + generation + ":" + json.writeValueAsString(
                    List.of(origin, destination, date.toString(), page.getPageNumber(), page.getPageSize(), sorts));
            String value = redis.opsForValue().get(key);
            if (value != null) {
                Result hit = json.readValue(value, Result.class);
                return new PageImpl<>(hit.content(), page, hit.total());
            }
        } catch (DataAccessException | JacksonException unavailable) {
            return database.get();
        }
        var fresh = database.get();
        try {
            redis.opsForValue().set(key, json.writeValueAsString(new Result(fresh.getContent(), fresh.getTotalElements())), TTL);
        } catch (DataAccessException | JacksonException unavailable) {
            // Return the database result while the cache is unavailable.
        }
        return fresh;
    }

    public void invalidate() {
        if (!enabled) return;
        try {
            redis.opsForValue().set(GENERATION, UUID.randomUUID().toString());
        } catch (DataAccessException unavailable) {
            // A missed invalidation is bounded by the page TTL.
        }
    }
}
