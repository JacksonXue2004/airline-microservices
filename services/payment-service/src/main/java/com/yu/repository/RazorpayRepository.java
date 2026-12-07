package com.yu.repository;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RazorpayRepository {
    public record Checkout(String booking, String orderId, String paymentId, long cents) {}
    private final JdbcTemplate db;
    public RazorpayRepository(JdbcTemplate db) { this.db = db; }

    public Checkout lockBooking(String booking) {
        return lookup("SELECT * FROM razorpay_checkout WHERE booking_id=? FOR UPDATE", booking);
    }
    public Checkout lockOrder(String order) {
        return lookup("SELECT * FROM razorpay_checkout WHERE order_id=? FOR UPDATE", order);
    }
    private Checkout lookup(String sql, String id) {
        List<Checkout> rows = db.query(sql,(rs,n) -> new Checkout(rs.getString("booking_id"),
                rs.getString("order_id"),rs.getString("payment_id"),rs.getLong("cents")),id);
        return rows.isEmpty() ? null : rows.get(0);
    }
    public void reserve(String booking, long cents) {
        db.update("INSERT INTO razorpay_checkout(booking_id,cents) VALUES (?,?) ON DUPLICATE KEY UPDATE booking_id=booking_id",booking,cents);
    }
    public void attachOrder(String booking, String order) {
        db.update("UPDATE razorpay_checkout SET order_id=? WHERE booking_id=?",order,booking);
    }
    public void capture(Checkout row,String payment) {
        db.update("UPDATE razorpay_checkout SET payment_id=? WHERE booking_id=?",payment,row.booking());
        db.update("UPDATE payment SET status='PAID' WHERE booking_id=? AND status='PENDING'",row.booking());
        db.update("INSERT INTO payment_outbox(booking_id,outcome) VALUES (?,'PAID')",row.booking());
    }
}
