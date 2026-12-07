package com.yu.repository;

import com.yu.payload.response.SeatInventory;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class InventoryReadRepository {
    private final JdbcTemplate db;

    public SeatInventory snapshot(long flightId,int initialSeats) {
        return db.queryForObject("""
                SELECT COALESCE(MAX(st.capacity), ?) AS capacity,
                       COUNT(CASE WHEN h.accepted AND s.booking_id IS NULL
                                  AND h.expires_at > CURRENT_TIMESTAMP(6) THEN 1 END) AS held,
                       COUNT(s.booking_id) AS sold
                FROM stock st
                LEFT JOIN seat_hold h ON h.flight_id=st.flight_id
                LEFT JOIN sold_seat s ON s.booking_id=h.booking_id
                WHERE st.flight_id=?
                """,(rs,n)->{
                    int capacity=rs.getInt("capacity"), held=rs.getInt("held"), sold=rs.getInt("sold");
                    return new SeatInventory(capacity,held,sold,capacity-held-sold);
                },initialSeats,flightId);
    }
}
