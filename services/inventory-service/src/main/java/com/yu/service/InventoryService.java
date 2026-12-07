package com.yu.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class InventoryService {
    private final JdbcTemplate db;
    private final com.yu.repository.InventoryReadRepository inventoryRead;
    public com.yu.payload.response.SeatInventory snapshot(long flightId,int initialSeats) {
        return inventoryRead.snapshot(flightId,initialSeats);
    }
    public record Request(long flightId,int initialSeats,Instant quoteUntil,Instant expiresAt) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public boolean settle(UUID booking, boolean paid) {
        String id=booking.toString();
        Long flight=db.queryForObject("SELECT flight_id FROM seat_hold WHERE booking_id=?",Long.class,id);
        db.queryForObject("SELECT capacity FROM stock WHERE flight_id=? FOR UPDATE",Integer.class,flight);
        if(db.queryForObject("SELECT COUNT(*) FROM sold_seat WHERE booking_id=?",Integer.class,id)>0) return true;
        if(!paid) {
            db.update("UPDATE seat_hold SET accepted=false WHERE booking_id=?",id);
            return false;
        }
        return db.update("""
                INSERT INTO sold_seat SELECT booking_id FROM seat_hold
                WHERE booking_id=? AND accepted AND expires_at>CURRENT_TIMESTAMP(6)
                """,id)==1;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public boolean reserve(UUID booking,Request request) {
        if(request.initialSeats()<0 || request.flightId()<1 || request.expiresAt()==null || request.quoteUntil()==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        // The insert/update acquires the flight's exclusive InnoDB row lock until commit.
        db.update("INSERT INTO stock VALUES (?,?) ON DUPLICATE KEY UPDATE capacity=capacity",
                request.flightId(),request.initialSeats());
        var existing=db.query("SELECT accepted FROM seat_hold WHERE booking_id=?",
                (rs,n)->rs.getBoolean(1),booking.toString());
        if(!existing.isEmpty()) return existing.get(0);
        int capacity=db.queryForObject("SELECT capacity FROM stock WHERE flight_id=?",Integer.class,request.flightId());
        long used=db.queryForObject("SELECT COUNT(*) FROM seat_hold h LEFT JOIN sold_seat s ON s.booking_id=h.booking_id WHERE flight_id=? AND accepted AND (expires_at>CURRENT_TIMESTAMP(6) OR s.booking_id IS NOT NULL)",
                Long.class,request.flightId());
        boolean accepted=used<capacity && Instant.now().isBefore(request.quoteUntil()) && Instant.now().isBefore(request.expiresAt());
        db.update("INSERT INTO seat_hold(booking_id,flight_id,expires_at,accepted) VALUES (?,?,?,?)",
                booking.toString(),request.flightId(),Timestamp.from(request.expiresAt()),accepted);
        return accepted;
    }
}
