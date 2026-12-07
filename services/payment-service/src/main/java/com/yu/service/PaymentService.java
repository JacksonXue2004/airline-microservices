package com.yu.service;

import java.math.BigDecimal;
import com.yu.repository.RazorpayRepository;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentService {
    public record Trip(String id,BigDecimal fareUsd,String state) {}
    public record Receipt(String bookingId,String status,BigDecimal amount) {}
    private final JdbcTemplate db;
    private final RestClient bookings;

    private final RazorpayClient provider;
    private final RazorpayRepository orders;
    public PaymentService(JdbcTemplate db, RazorpayClient provider, RazorpayRepository orders,
                          @org.springframework.beans.factory.annotation.Value("${booking.url:http://booking:5012}") String url) {
        this.provider=provider;
        this.orders=orders;
        this.db=db;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        bookings=RestClient.builder().requestFactory(factory).baseUrl(url).build();
    }

    private Receipt receipt(String id,long user) {
        return db.query("SELECT amount,status FROM payment WHERE booking_id=? AND user_id=?",
            (rs,n)->new Receipt(id,rs.getString("status"),rs.getBigDecimal("amount")),id,user).stream().findFirst().orElse(null);
    }

    private Trip payable(String id,long user) {
        Trip trip;
        try {
            trip=bookings.get().uri("/api/bookings/{id}",id).header("X-User-Id",Long.toString(user))
                    .retrieve().requiredBody(Trip.class);
        } catch(HttpClientErrorException.NotFound ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch(RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Booking service unavailable",ex);
        }
        if(!"HELD".equals(trip.state())) throw new ResponseStatusException(HttpStatus.CONFLICT,"Booking is not payable");
        return trip;
    }

    public record Checkout(String key, String orderId, long amount, String currency) {}
    @Transactional
    public Checkout checkout(UUID booking,long user) {
        if (!provider.enabled()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String id=booking.toString();
        Trip trip=payable(id,user);
        long cents=trip.fareUsd().movePointRight(2).longValueExact();
        db.update("INSERT INTO payment VALUES (?,?,?,'PENDING') ON DUPLICATE KEY UPDATE booking_id=booking_id",id,user,trip.fareUsd());
        Receipt existing=receipt(id,user);
        if (existing==null || !"PENDING".equals(existing.status())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        orders.reserve(id,cents);
        var row=orders.lockBooking(id);
        String order=row.orderId();
        if (order==null) {
            order=provider.order(id,cents).id();
            orders.attachOrder(id,order);
        }
        return new Checkout(provider.publicKey(),order,cents,"USD");
    }

    @Transactional
    public void capture(String order,String payment,long amount,String currency) {
        var row=orders.lockOrder(order);
        if (row==null) return; // Other orders can share the merchant account.
        if (!"USD".equals(currency) || row.cents()!=amount || payment==null || !payment.matches("pay_[a-zA-Z0-9]+"))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Payment does not match this order");
        if (payment.equals(row.paymentId())) return;
        if (row.paymentId()!=null) throw new ResponseStatusException(HttpStatus.CONFLICT);
        orders.capture(row,payment);
    }

    @Transactional
    public Receipt simulate(UUID booking,long user,boolean success) {
        if (provider.enabled()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String id=booking.toString();
        Receipt prior=receipt(id,user);
        if(prior!=null) return prior;
        Trip trip=payable(id,user);
        String outcome=success?"PAID":"FAILED";
        db.update("INSERT INTO payment VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE booking_id=booking_id",id,user,trip.fareUsd(),outcome);
        // Locking read also sees the winning row when two callback requests race.
        String accepted=db.queryForObject("SELECT status FROM payment WHERE booking_id=? AND user_id=? FOR UPDATE",String.class,id,user);
        db.update("INSERT INTO payment_outbox(booking_id,outcome) VALUES (?,?) ON DUPLICATE KEY UPDATE booking_id=booking_id",id,accepted);
        return new Receipt(id,accepted,trip.fareUsd());
    }
    @Transactional
    public void refund(UUID id) {
        var checkout=orders.lockBooking(id.toString());
        if (checkout!=null) provider.refund(id.toString(),checkout.paymentId(),checkout.cents());
        db.update("UPDATE payment SET status='REFUNDED' WHERE booking_id=? AND status='PAID'",id.toString());
        if(!"REFUNDED".equals(db.queryForObject("SELECT status FROM payment WHERE booking_id=?",String.class,id.toString())))
            throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
}
