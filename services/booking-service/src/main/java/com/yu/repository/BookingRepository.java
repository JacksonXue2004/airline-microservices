package com.yu.repository;

import com.yu.payload.response.ReservationQuote;
import java.math.BigDecimal;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class BookingRepository {
    private final JdbcTemplate db;
    public record Booking(String id,long flightId,String flightNumber,String departure,BigDecimal fareUsd,
                          Instant expiresAt,String state,int initialSeats,Instant quoteUntil) {}
    private Booking map(ResultSet rs,int n) throws SQLException {
        var expiry=rs.getTimestamp("expires_at").toInstant();
        String state=rs.getString("state");
        if(!expiry.isAfter(Instant.now()) && (state.equals("HELD") || state.equals("PENDING"))) state="EXPIRED";
        return new Booking(rs.getString("id"),rs.getLong("flight_id"),rs.getString("flight_number"),
                rs.getString("departure"),rs.getBigDecimal("fare_usd"),expiry,state,rs.getInt("initial_seats"),
                rs.getTimestamp("quote_until").toInstant());
    }
    public Optional<Booking> byKey(long user,UUID key) {
        return db.query("SELECT * FROM booking WHERE user_id=? AND request_key=?",this::map,user,key.toString()).stream().findFirst();
    }
    public Optional<Booking> byId(long user, UUID id) {
        return db.query("SELECT * FROM booking WHERE user_id=? AND id=?",this::map,user,id.toString()).stream().findFirst();
    }
    public List<Booking> list(long user) {
        return db.query("SELECT * FROM booking WHERE user_id=? ORDER BY expires_at DESC,id",this::map,user);
    }
    @org.springframework.transaction.annotation.Transactional
    public void create(long user,UUID key,ReservationQuote q,String email) {
        db.update("""
            INSERT INTO booking(id,user_id,request_key,flight_id,flight_number,departure,quote_id,fare_usd,
                    initial_seats,quote_until,expires_at,state) VALUES (?,?,?,?,?,?,?,?,?,?,?,'PENDING')
            ON DUPLICATE KEY UPDATE request_key=request_key
            """,UUID.randomUUID().toString(),user,key.toString(),q.flightId(),q.flightNumber(),q.departure(),
                q.id(),q.fareUsd(),q.initialSeats(),Timestamp.from(q.validUntil()),Timestamp.from(Instant.now().plusSeconds(600)));
        rememberRecipient(user,key,email);
    }
    private void rememberRecipient(long user,UUID key,String email) {
        db.update("""
            INSERT INTO ticket_delivery(booking_id,recipient)
            SELECT id,? FROM booking WHERE user_id=? AND request_key=?
            ON DUPLICATE KEY UPDATE booking_id=ticket_delivery.booking_id
            """,email,user,key.toString());
    }
    public void requestCancellation(long user,UUID id) {
        db.update("""
                UPDATE booking SET state='CANCEL_PENDING'
                WHERE user_id=? AND id=? AND state='HELD' AND expires_at>CURRENT_TIMESTAMP(6)
                """,user,id.toString());
    }
    public List<String> pendingCancellations() {
        return db.queryForList("SELECT id FROM booking WHERE state='CANCEL_PENDING' ORDER BY expires_at LIMIT 50",String.class);
    }
    public void finishCancellation(String id,boolean sold) {
        db.update("UPDATE booking SET state=? WHERE id=? AND state='CANCEL_PENDING'",sold?"CONFIRMED":"CANCELLED",id);
    }
    public void decide(String id,boolean accepted) {
        db.update("UPDATE booking SET state=? WHERE id=? AND state='PENDING'",accepted?"HELD":"DECLINED",id);
    }
}
