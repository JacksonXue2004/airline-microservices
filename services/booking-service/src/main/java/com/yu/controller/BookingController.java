package com.yu.controller;

import com.yu.service.BookingService;
import com.yu.repository.BookingRepository.Booking;
import java.util.*;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/bookings")
@RequiredArgsConstructor
public class BookingController {
    private final BookingService service;
    public record Request(long flightId) {}
    public record Trip(String id,long flightId,String flightNumber,String departure,BigDecimal fareUsd,Instant expiresAt,String state) {
        static Trip from(Booking b) {return new Trip(b.id(),b.flightId(),b.flightNumber(),b.departure(),b.fareUsd(),b.expiresAt(),b.state());}
    }
    @PostMapping
    public Trip reserve(@RequestHeader("X-User-Id") long user,@RequestHeader("Idempotency-Key") UUID key,
                        @RequestHeader("X-User-Email") String email,@RequestBody Request request) {
        return Trip.from(service.reserve(user,key,request.flightId(),email));
    }
    @GetMapping
    public List<Trip> list(@RequestHeader("X-User-Id") long user) { return service.list(user).stream().map(Trip::from).toList(); }
    @PostMapping("/{id}/cancel")
    public org.springframework.http.ResponseEntity<Trip> cancel(@RequestHeader("X-User-Id") long user,@PathVariable UUID id) {
        var trip=Trip.from(service.cancel(user,id));
        return org.springframework.http.ResponseEntity.status("CANCEL_PENDING".equals(trip.state()) ? 202 : 200).body(trip);
    }
    @GetMapping("/{id}")
    public Trip detail(@RequestHeader("X-User-Id") long user,@PathVariable UUID id) { return Trip.from(service.get(user,id)); }
}
