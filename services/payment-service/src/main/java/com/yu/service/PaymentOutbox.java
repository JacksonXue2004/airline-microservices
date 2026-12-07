package com.yu.service;

import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentOutbox {
    private final JdbcTemplate db;
    private final KafkaTemplate<String,String> kafka;
    public PaymentOutbox(JdbcTemplate db,KafkaTemplate<String,String> kafka) { this.db=db;this.kafka=kafka; }

    @Scheduled(fixedDelay=1000)
    public void publish() throws Exception {
        var rows=db.queryForList("SELECT booking_id,outcome FROM payment_outbox WHERE NOT sent ORDER BY booking_id LIMIT 50");
        for(var row:rows) {
            String id=(String)row.get("booking_id");
            kafka.send("airline.payment.result.v1",id,(String)row.get("outcome")).get(6,TimeUnit.SECONDS);
            db.update("UPDATE payment_outbox SET sent=true WHERE booking_id=?",id);
        }
    }
}
