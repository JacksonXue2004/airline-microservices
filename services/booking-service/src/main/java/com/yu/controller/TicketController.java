package com.yu.controller;

import com.yu.service.BookingService;
import com.yu.service.ElectronicTicket;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TicketController {
    private final BookingService bookings;
    public TicketController(BookingService bookings) { this.bookings=bookings; }
    @GetMapping(value="/api/bookings/{id}/ticket",produces="text/plain;charset=UTF-8")
    public ResponseEntity<String> download(@PathVariable UUID id,@RequestHeader("X-User-Id") long user) {
        var booking=bookings.get(user,id);
        if (!"CONFIRMED".equals(booking.state())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        var ticket=new ElectronicTicket(booking.id(),booking.flightNumber(),booking.departure(),booking.fareUsd());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"ticket-"+id+".txt\"")
                .body(ticket.document());
    }
}
