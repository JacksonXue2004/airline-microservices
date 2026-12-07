package com.yu.service;

import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class TicketPublisher {
    public record Notice(String recipient,String document) {}
    private record Delivery(ElectronicTicket ticket,String recipient) {}
    private final JdbcTemplate db;
    private final KafkaTemplate<String,String> kafka;
    private final ObjectMapper json;
    public TicketPublisher(JdbcTemplate db,KafkaTemplate<String,String> kafka,ObjectMapper json) {
        this.db=db;
        this.kafka=kafka;
        this.json=json;
    }
    @Scheduled(fixedDelay=2000)
    public void publish() throws Exception {
        var ready=db.query("""
                SELECT b.id,b.flight_number,b.departure,b.fare_usd,d.recipient
                FROM ticket_delivery d JOIN booking b ON b.id=d.booking_id
                WHERE d.published=false AND b.state='CONFIRMED' ORDER BY b.id LIMIT 50
                """,(rs,n)->new Delivery(new ElectronicTicket(rs.getString("id"),rs.getString("flight_number"),
                        rs.getString("departure"),rs.getBigDecimal("fare_usd")),rs.getString("recipient")));
        for (var row:ready) {
            var ticket=row.ticket();
            String payload=json.writeValueAsString(new Notice(row.recipient(),ticket.document()));
            kafka.send("airline.ticket.issued.v1",ticket.id(),payload).get(6,TimeUnit.SECONDS);
            db.update("UPDATE ticket_delivery SET published=true WHERE booking_id=?",ticket.id());
        }
    }
}
